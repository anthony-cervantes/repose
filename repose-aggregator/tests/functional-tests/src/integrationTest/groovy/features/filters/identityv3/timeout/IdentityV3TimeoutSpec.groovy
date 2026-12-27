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
package features.filters.identityv3.timeout

import org.joda.time.DateTime
import org.openrepose.framework.test.ReposeValveTest
import org.openrepose.framework.test.mocks.MockIdentityV3Service
import org.rackspace.deproxy.Deproxy
import org.rackspace.deproxy.MessageChain
import spock.lang.Shared

abstract class IdentityV3TimeoutSpec extends ReposeValveTest {
    // A 10-second response must succeed on the named pool (15 s) and time out on the default (6 s).
    private static final int BETWEEN_POOLS = 10000
    @Shared private MockIdentityV3Service identity
    @Shared private String poolId

    protected void startIdentity(String selectedPool = null) {
        poolId = selectedPool
        deproxy = new Deproxy()
        deproxy.addEndpoint(properties.targetPort, 'origin service')
        identity = new MockIdentityV3Service(properties.identityPort, properties.targetPort)
        deproxy.addEndpoint(properties.identityPort, 'identity service', null, identity.handler)

        def params = properties.defaultTemplateParams
        repose.configurationProvider.applyConfigs('common', params)
        repose.configurationProvider.applyConfigs('features/filters/identityv3', params)
        repose.configurationProvider.applyConfigs('features/filters/identityv3/timeout', params)
        if (poolId) {
            repose.configurationProvider.applyConfigs('features/filters/identityv3/timeout/pool',
                params + [identityPoolId: poolId])
        }
        repose.start()
        waitUntilReadyToServiceRequests('401')
    }

    private MessageChain requestWithDelay(int delay) {
        identity.resetCounts()
        identity.client_token = UUID.randomUUID().toString()
        identity.tokenExpiresAt = DateTime.now().plusDays(1)
        identity.sleeptime = delay
        reposeLogSearch.cleanLog()
        deproxy.makeRequest(url: "$reposeEndpoint/servers/${identity.client_domainid}/",
            headers: ['content-type': 'application/json', 'X-Subject-Token': identity.client_token])
    }

    def "Identity V3 HTTP client using connection pool"() {
        when:
        def exchange = requestWithDelay(poolId == 'keystone-v3-pool' ? BETWEEN_POOLS : 250)

        then:
        exchange.receivedResponse.code == '200'
        exchange.handlings.size() == 1
        identity.validateTokenCount == 1
        if (poolId == 'keystone-v3') {
            assert reposeLogSearch.awaitByString('Client keystone-v3 not available -- returning the default client')
        }
    }

    def "Identity V3 HTTP client using connection pool time out"() {
        when:
        def exchange = requestWithDelay(poolId == 'keystone-v3-pool' ? 20000 : BETWEEN_POOLS)

        then:
        exchange.receivedResponse.code == '500'
        exchange.handlings.empty
        identity.generateTokenCount + identity.validateTokenCount > 0
        reposeLogSearch.awaitByString('OpenStack Identity service could not be reached')
        !reposeLogSearch.searchByString('NullPointerException')
    }
}
