/*
 * _=_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_=
 * Repose
 * _-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-
 * Copyright (C) 2010 - 2015 Rackspace US, Inc.
 * _-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 * =_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_=_
 */
package features.filters

import features.filters.keystonev2.AtomFeedResponseSimulator
import groovy.xml.MarkupBuilder
import org.openrepose.framework.test.ReposeValveTest
import org.openrepose.framework.test.mocks.MockIdentityV2Service
import org.openrepose.framework.test.mocks.MockIdentityV3Service
import org.rackspace.deproxy.Deproxy
import org.rackspace.deproxy.Endpoint
import org.rackspace.deproxy.MessageChain
import org.rackspace.deproxy.Request
import org.rackspace.deproxy.Response
import spock.lang.Shared

import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CountDownLatch

import static java.util.concurrent.TimeUnit.SECONDS

abstract class IdentityCacheInvalidationSpec extends ReposeValveTest {
    @Shared final Queue<Closure<Response>> pages = new ConcurrentLinkedQueue<>()
    @Shared AtomFeedResponseSimulator feed
    @Shared Endpoint origin
    @Shared def identity

    protected abstract boolean isV3()
    protected abstract boolean isAuthenticatedFeed()

    def setupSpec() {
        deproxy = new Deproxy()
        reposeLogSearch.cleanLog()
        origin = deproxy.addEndpoint(properties.targetPort, 'origin service')
        identity = isV3() ? new MockIdentityV3Service(properties.identityPort, properties.targetPort) :
                new MockIdentityV2Service(properties.identityPort, properties.targetPort)
        deproxy.addEndpoint(properties.identityPort, 'identity service', null, identity.handler)
        String feedToken = null
        if (isAuthenticatedFeed()) {
            def auth = new MockIdentityV2Service(properties.identityPort2, properties.targetPort)
            feedToken = UUID.randomUUID().toString()
            auth.admin_token = feedToken
            deproxy.addEndpoint(properties.identityPort2, 'feed authentication', null, auth.handler)
        }

        feed = new AtomFeedResponseSimulator(properties.atomPort)
        // The first poll sets the high water mark. Publish events only after that read.
        def firstPoll = expectEmptyPoll()
        deproxy.addEndpoint(properties.atomPort, 'atom service', null, { Request request ->
            if (request.headers.getFirstValue('X-Auth-Token') != feedToken) return new Response(401)
            (pages.poll() ?: feed.handler).call(request)
        })

        // Count datastore misses without a second cache in the HTTP client.
        Map params = properties.defaultTemplateParams + [identityHttpCacheMillis: 0]
        String feedType = isAuthenticatedFeed() ? 'authenticated' : 'unauthenticated'
        String filter = isV3() ? 'features/filters/identityv3' : 'features/filters/keystonev2'
        repose.configurationProvider.applyConfigs('common', params)
        repose.configurationProvider.applyConfigs("$filter/common", params)
        repose.configurationProvider.applyConfigs("$filter/atom", params)
        repose.configurationProvider.applyConfigs("features/services/atomfeed/$feedType", params)
        repose.start()
        assert firstPoll.await(15, SECONDS)
    }

    def setup() {
        identity.resetHandlers()
        identity.client_token = UUID.randomUUID().toString()
        identity.client_userid = UUID.randomUUID().toString()
        assertForwarded(1)
        assertForwarded(0)
    }

    def cleanupSpec() {
        // Stop polling before the base class closes the feed endpoint.
        repose?.stop()
    }

    def "token invalidation forces a fresh identity check"() {
        when:
        def result = revoke(feed.atomEntryForTokenInvalidation(token: identity.client_token))

        then:
        result.receivedResponse.code == '401'
        result.handlings.empty
        identity.validateTokenCount == 1
    }

    def "a user update refreshes both token and group membership"() {
        when:
        publish(feed.atomEntryForUserUpdate(userId: identity.client_userid.toString()))

        then:
        assertForwarded(1)
    }

    def "a token revocation record invalidates cached tokens for the user"() {
        when:
        def result = revoke(feed.atomEntryForTokenRevocationRecord(userId: identity.client_userid.toString()))

        then:
        result.receivedResponse.code == '401'
        result.handlings.empty
        identity.validateTokenCount == 1
    }

    private MessageChain revoke(Closure<MarkupBuilder> entry) {
        identity.validateTokenHandler = { Object... args -> new Response(404) }
        publish(entry)
        requestWithToken()
    }

    void assertForwarded(int lookups) {
        def result = requestWithToken()
        assert result.receivedResponse.code == '200'
        assert result.handlings*.endpoint == [origin]
        assert identity.validateTokenCount == lookups
        assert identity.getGroupsCount == lookups
    }

    private MessageChain requestWithToken() {
        identity.resetCounts()
        String header = isV3() ? 'X-Subject-Token' : 'X-Auth-Token'
        deproxy.makeRequest(url: reposeEndpoint, method: 'GET', headers: [(header): identity.client_token])
    }

    private void publish(Closure<MarkupBuilder> entry) {
        // Polling and notification run on different actors. The listener handles entries in
        // order, so it must finish the invalidation before it starts this unrelated entry.
        String markerId = "urn:uuid:${UUID.randomUUID()}"
        def marker = feed.atomEntryForTokenInvalidation(id: markerId, token: 'unrelated-token')
        pages.add(feed.handlerWithEntries([entry, marker]))
        assert expectEmptyPoll().await(15, SECONDS)
        reposeLogSearch.awaitByString("<atom:id>$markerId</atom:id>", 1, 15, SECONDS)
        assert !reposeLogSearch.searchByString('Feed was unable to be read')
    }

    private CountDownLatch expectEmptyPoll() {
        def polled = new CountDownLatch(1)
        pages.add({ Request request ->
            def response = feed.handler.call(request)
            polled.countDown()
            response
        })
        polled
    }
}
