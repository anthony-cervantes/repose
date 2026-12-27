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
package features.filters.keystonev2basicauth

import jakarta.ws.rs.core.HttpHeaders
import org.apache.commons.codec.binary.Base64
import org.openrepose.framework.test.ReposeValveTest
import org.openrepose.framework.test.mocks.MockIdentityV2Service
import org.rackspace.deproxy.Deproxy
import spock.lang.Shared
import spock.lang.Tag
import spock.lang.Unroll

@Tag("scaffold.category.Identity")
class BasicAuthCacheTimeoutTest extends ReposeValveTest {
    // The first exchange can include a cold start of the downstream Keystone filter.
    private static final int CACHE_TTL_MILLIS = 10_000
    @Shared MockIdentityV2Service identity

    def setupSpec() {
        def params = properties.defaultTemplateParams + [cacheTtlMillis: CACHE_TTL_MILLIS]
        repose.configurationProvider.applyConfigs('common', params)
        repose.configurationProvider.applyConfigs('features/filters/keystonev2basicauth', params)
        repose.configurationProvider.applyConfigs('features/filters/keystonev2basicauth/cache', params)

        deproxy = new Deproxy()
        deproxy.addEndpoint(properties.targetPort, 'origin service')
        identity = new MockIdentityV2Service(properties.identityPort, properties.targetPort)
        identity.checkTokenValid = true
        deproxy.addEndpoint(properties.identityPort, 'identity service', null, identity.handler)
        repose.start()
    }

    @Unroll("Basic authentication #behavior")
    def "a token is reused until its cache entry expires"() {
        given:
        identity.client_apikey = UUID.randomUUID().toString()
        identity.client_token = UUID.randomUUID().toString()
        def encoded = Base64.encodeBase64URLSafeString("${identity.client_username}:${identity.client_apikey}".bytes)
        def headers = [(HttpHeaders.AUTHORIZATION): "Basic $encoded".toString()]

        when:
        def first = deproxy.makeRequest(url: reposeEndpoint, method: 'GET', headers: headers)
        def issued = identity.generateTokenCount
        if (expired) sleep(CACHE_TTL_MILLIS + 100)
        def second = deproxy.makeRequest(url: reposeEndpoint, method: 'GET', headers: headers)

        then:
        [first, second].each { chain ->
            assert chain.receivedResponse.code == '200'
            assert chain.handlings.size() == 1
            def sent = chain.handlings.first().request.headers
            assert sent.getCountByName('X-Auth-Token') == 1
            assert sent.getFirstValue('X-Auth-Token') == identity.client_token
        }
        first.orphanedHandlings.any { it.request.method == 'POST' && it.request.path == '/v2.0/tokens' }
        second.orphanedHandlings.size() == newTokens
        second.orphanedHandlings.every { it.request.method == 'POST' && it.request.path == '/v2.0/tokens' }
        identity.generateTokenCount == issued + newTokens

        where:
        expired | newTokens | behavior
        false   | 0         | 'reuses a cached token'
        true    | 1         | 'requests a fresh token after expiry'
    }
}
