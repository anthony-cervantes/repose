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
package features.filters.keystonev2.timeout

import features.filters.keystonev2.KeystoneV2Spec
import org.joda.time.DateTime
import org.rackspace.deproxy.MessageChain
import spock.lang.Shared

import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

abstract class KeystoneTimeoutSpec extends KeystoneV2Spec {
    @Shared private int timeoutSeconds

    protected void startTimeout(int defaultSeconds, int namedSeconds, String poolId = null) {
        timeoutSeconds = poolId == 'keystone-v2-pool' ? namedSeconds : defaultSeconds
        def layers = ['timeout', poolId ? 'timeout/pool' : 'timeout/nopool']
        startKeystone(layers, [defaultTimeout: defaultSeconds * 1000, namedTimeout: namedSeconds * 1000,
            poolId: poolId])
    }

    private MessageChain validateAfter(int seconds) {
        identity.resetCounts()
        identity.client_token = UUID.randomUUID().toString()
        identity.tokenExpiresAt = DateTime.now().plusDays(1)
        identity.client_tenantid = 613
        identity.service_admin_role = 'not-admin'
        identity.client_userid = 1234
        // Delay validation only. Admin authentication can run on either request.
        def release = new CountDownLatch(1)
        identity.validateTokenHandler = { token, tenant, request ->
            def response = identity.validateToken(token, tenant, request)
            release.await(seconds, TimeUnit.SECONDS)
            response
        }
        reposeLogSearch.cleanLog()
        try {
            deproxy.makeRequest(url: "$reposeEndpoint/servers/613/",
                headers: ['content-type': 'application/json', 'X-Auth-Token': identity.client_token])
        } finally {
            release.countDown()
        }
    }

    def "validation finishes within the selected pool timeout"() {
        when:
        def exchange = validateAfter(timeoutSeconds - 5)

        then:
        exchange.receivedResponse.code == '200'
        exchange.handlings.size() == 1
        identity.validateTokenCount == 1
    }

    def "validation exceeding the selected pool timeout fails without reaching the origin"() {
        when:
        def exchange = validateAfter(timeoutSeconds + 5)

        then:
        exchange.receivedResponse.code == '504'
        exchange.handlings.empty
        identity.validateTokenCount == 1
        reposeLogSearch.awaitByString('Failure communicating with Identity during validate token request')
        !reposeLogSearch.searchByString('NullPointerException')
    }
}
