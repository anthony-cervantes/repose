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
package features.filters.keystonev2basicauth.timeout

import org.openrepose.framework.test.ReposeValveTest
import org.openrepose.framework.test.mocks.MockIdentityV2Service
import org.rackspace.deproxy.Deproxy
import org.rackspace.deproxy.MessageChain
import spock.lang.Shared

import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

import static java.nio.charset.StandardCharsets.UTF_8

abstract class BasicAuthTimeoutSpec extends ReposeValveTest {
    @Shared private MockIdentityV2Service identity
    @Shared private boolean namedPool

    protected void startBasicAuth(String poolId = null) {
        namedPool = poolId == 'basicauth-pool'
        deproxy = new Deproxy()
        deproxy.addEndpoint(properties.targetPort, 'origin service')
        identity = new MockIdentityV2Service(properties.identityPort, properties.targetPort)
        identity.checkTokenValid = true
        deproxy.addEndpoint(properties.identityPort, 'identity service', null, identity.handler)

        def params = properties.defaultTemplateParams
        repose.configurationProvider.applyConfigs('common', params)
        repose.configurationProvider.applyConfigs('features/filters/keystonev2basicauth', params)
        if (poolId) {
            repose.configurationProvider.applyConfigs('features/filters/keystonev2basicauth/timeout', params + [poolId: poolId])
        }
        repose.start()
        waitUntilReadyToServiceRequests('401')
    }

    private MessageChain authenticateAfter(int seconds) {
        identity.client_apikey = UUID.randomUUID().toString()
        identity.client_token = UUID.randomUUID().toString()
        String credentials = "${identity.client_username}:${identity.client_apikey}"
        def authorization = 'Basic ' + Base64.encoder.encodeToString(credentials.getBytes(UTF_8))
        def release = new CountDownLatch(1)
        identity.generateTokenHandler = { request, xml ->
            def response = identity.generateToken(request, xml)
            if (request.body.toString().contains(identity.client_apikey)) {
                release.await(seconds, TimeUnit.SECONDS)
            }
            response
        }
        reposeLogSearch.cleanLog()
        try {
            deproxy.makeRequest(url: reposeEndpoint, headers: [Authorization: authorization])
        } finally {
            release.countDown()
        }
    }

    // A 25-second response separates the named pool (20 s) from the default pool (30 s).
    def "the identity token is forwarded when basic authentication finishes in time"() {
        when:
        def exchange = authenticateAfter(namedPool ? 15 : 25)

        then:
        exchange.receivedResponse.code == '200'
        exchange.handlings.size() == 1
        def headers = exchange.handlings.first().request.headers
        headers.getCountByName('X-Auth-Token') == 1
        headers.getFirstValue('X-Auth-Token') == identity.client_token
        !headers.contains('auth-proxy')
        if (namedPool) {
            assert exchange.orphanedHandlings.first().request.headers.getFirstValue('auth-proxy') == 'testing'
        }
    }

    def "a basic authentication timeout stops the request before the origin"() {
        when:
        def exchange = authenticateAfter(namedPool ? 25 : 35)

        then:
        exchange.receivedResponse.code == '500'
        exchange.handlings.empty
        reposeLogSearch.awaitByString('I/O error: Read timed out')
        !reposeLogSearch.searchByString('NullPointerException')
    }
}
