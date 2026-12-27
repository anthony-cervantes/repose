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

package features.services.atomfeed

import features.filters.keystonev2.AtomFeedResponseSimulator
import org.openrepose.framework.test.ReposeValveTest
import org.openrepose.framework.test.mocks.MockIdentityV2Service
import org.rackspace.deproxy.Deproxy
import org.rackspace.deproxy.Endpoint
import org.rackspace.deproxy.Request
import spock.lang.Shared
import spock.lang.Tag
import spock.lang.Unroll

import java.util.concurrent.CountDownLatch

import static java.util.concurrent.TimeUnit.SECONDS

@Tag("scaffold.category.Services")
class AtomFeedServiceConnectionPoolTest extends ReposeValveTest {

    @Shared Endpoint atomEndpoint
    @Shared Endpoint identityEndpoint
    @Shared AtomFeedResponseSimulator feed

    private final CountDownLatch firstPoll = new CountDownLatch(1)
    private MockIdentityV2Service identity
    private volatile String identityPool
    private volatile String feedPool

    def setupSpec() {
        deproxy = new Deproxy()
        feed = new AtomFeedResponseSimulator(properties.atomPort)
        atomEndpoint = deproxy.addEndpoint(properties.atomPort, 'atom service')
        identityEndpoint = deproxy.addEndpoint(properties.identityPort, 'identity service')
        deproxy.addEndpoint(properties.targetPort, 'origin service')
    }

    def setup() {
        reposeLogSearch.cleanLog()
        identity = new MockIdentityV2Service(properties.identityPort, properties.targetPort)
        identityEndpoint.defaultHandler = { Request request ->
            identityPool = request.headers.getFirstValue('X-Pool-Id')
            identity.handler(request)
        }
        atomEndpoint.defaultHandler = { Request request ->
            def response = feed.handler.call(request)
            firstPoll.countDown()
            response
        }
    }

    def cleanup() {
        repose?.stop()
    }

    private void startFeed(String id) {
        Map params = properties.defaultTemplateParams + ['atom-feed-id': id]
        repose.configurationProvider.applyConfigs('common', params)
        repose.configurationProvider.applyConfigs('features/services/atomfeed', params)
        repose.start()
        repose.waitForNon500FromUrl(reposeEndpoint)
    }

    private void publish(int id, int delayMillis = 0) {
        // A successful first poll establishes the starting position, including after an authentication timeout.
        assert firstPoll.await(15, SECONDS)
        def handler = feed.handlerWithEntry(feed.atomEntryForTokenInvalidation(id: "urn:uuid:$id"))
        atomEndpoint.defaultHandler = { Request request ->
            feedPool = request.headers.getFirstValue('X-Pool-Id')
            if (delayMillis) sleep(delayMillis)
            handler(request)
        }
    }

    private void awaitEntry(int id, int timeoutSeconds = 6) {
        reposeLogSearch.awaitByString("<atom:id>urn:uuid:$id</atom:id>", 2, timeoutSeconds, SECONDS)
    }

    @Unroll
    def "when an #feedType atom feed is configured with connection pool #connectionPool, it uses the #expectedPoolId pool"() {
        given:
        startFeed(atomFeedId)

        when:
        publish(entryId)
        awaitEntry(entryId)

        then:
        feedPool == expectedPoolId

        where:
        feedType          | connectionPool          | atomFeedId                 | expectedPoolId          | entryId
        "unauthenticated" | "<none>"                | "unauth-feed-no-pool"      | "default-pool"          | 103
        "unauthenticated" | "atom-feed-pool-unauth" | "unauth-feed-pool"         | "atom-feed-pool-unauth" | 105
        "unauthenticated" | "missing-pool-unauth"   | "unauth-feed-missing-pool" | "default-pool"          | 107
        "authenticated"   | "<none>"                | "auth-feed-no-pool"        | "default-pool"          | 109
        "authenticated"   | "atom-feed-pool-auth"   | "auth-feed-pool"           | "atom-feed-pool-auth"   | 111
        "authenticated"   | "missing-pool-auth"     | "auth-feed-missing-pool"   | "default-pool"          | 113
    }

    @Unroll
    def "when an authenticated atom feed is configured to #connectionPool, the authentication request uses the connection pool #expectedPoolId"() {
        given:
        startFeed(atomFeedId)

        when:
        publish(entryId)
        awaitEntry(entryId)

        then:
        identityPool == expectedPoolId

        where:
        connectionPool        | atomFeedId               | expectedPoolId        | entryId
        "<none>"              | "auth-feed-no-pool"      | "default-pool"        | 215
        "atom-feed-pool-auth" | "auth-feed-pool"         | "atom-feed-pool-auth" | 217
        "missing-pool-auth"   | "auth-feed-missing-pool" | "default-pool"        | 219
    }

    @Unroll
    def "when an #feedType atom feed times out, the next request still works"() {
        given:
        startFeed(atomFeedId)

        when: "the response exceeds the one-second socket timeout"
        publish(entryId, 2_000)
        reposeLogSearch.awaitByString("java.net.SocketTimeoutException: Read timed out", 1, 5, SECONDS)

        and: "the next poll receives a different entry"
        publish(entryId + 4)
        awaitEntry(entryId + 4, 10)

        then:
        feedPool == expectedPoolId
        reposeLogSearch.searchByString("<atom:id>urn:uuid:$entryId</atom:id>").empty

        where:
        feedType          | atomFeedId                 | expectedPoolId       | entryId
        "unauthenticated" | "unauth-feed-timeout-pool" | "small-timeout-pool" | 321
        "authenticated"   | "auth-feed-timeout-pool"   | "small-timeout-pool" | 323
    }

    def "when authentication takes too long, the atom feed service times out"() {
        given: "the sign-in takes longer than the 1.5-second limit"
        identityEndpoint.defaultHandler = { Request request ->
            sleep(2_500)
            identity.handler(request)
        }
        startFeed('auth-feed-auth-timeout')

        when: "authentication times out and then recovers"
        reposeLogSearch.awaitByString("timed out after \\[1500 milliseconds\\]", 1, 5, SECONDS)
        identityEndpoint.defaultHandler = identity.handler
        publish(429)
        awaitEntry(429)

        then:
        feedPool == 'default-pool'
    }
}
