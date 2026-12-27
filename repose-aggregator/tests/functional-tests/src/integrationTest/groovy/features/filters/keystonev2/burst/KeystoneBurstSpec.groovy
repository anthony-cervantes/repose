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
package features.filters.keystonev2.burst

import org.openrepose.framework.test.ReposeValveTest
import org.openrepose.framework.test.mocks.MockIdentityV2Service
import org.rackspace.deproxy.Deproxy
import spock.lang.Shared

import static org.openrepose.framework.test.ReposeLauncher.MAX_STARTUP_TIME

abstract class KeystoneBurstSpec extends ReposeValveTest {
    @Shared
    MockIdentityV2Service identity

    protected void startKeystone(String variant = null) {
        deproxy = new Deproxy()
        deproxy.addEndpoint(properties.targetPort, 'origin service')
        identity = new MockIdentityV2Service(properties.identityPort, properties.targetPort)
        deproxy.addEndpoint(properties.identityPort, 'identity service', null, identity.handler)

        def params = properties.defaultTemplateParams
        reposeLogSearch.cleanLog()
        repose.configurationProvider.applyConfigs('common', params)
        repose.configurationProvider.applyConfigs('features/filters/keystonev2/common', params)
        if (variant) {
            repose.configurationProvider.applyConfigs("features/filters/keystonev2/$variant", params)
        }
        repose.start()
        assert reposeLogSearch.awaitByString('Repose ready', 1, MAX_STARTUP_TIME)
    }

    protected void sendBurst(int clients, int calls, List<String> requiredHeaders, Closure<String> tokenFor) {
        runClients(clients) { user ->
            String token = tokenFor(user)
            calls.times {
                def chain = deproxy.makeRequest(url: reposeEndpoint, headers: ['X-Auth-Token': token])
                assert chain.receivedResponse.code == '200'
                assert chain.handlings.size() == 1
                def forwarded = chain.handlings.first().request.headers
                assert forwarded.getFirstValue('X-Auth-Token') == token
                requiredHeaders.each { header -> assert forwarded.getFirstValue(header) }
            }
        }
    }
}
