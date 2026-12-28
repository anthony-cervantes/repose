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
package features.filters.valkyrie

import spock.lang.Tag
import spock.util.concurrent.PollingConditions

@Tag("scaffold.category.Filters")
class ValkyrieAuthorizationCacheTest extends ValkyrieSpec {
    def setupSpec() {
        startValkyrie('valkyrie')
    }

    def setup() {
        fakeIdentityService.client_apikey = UUID.randomUUID().toString()
        fakeIdentityService.client_token = UUID.randomUUID().toString()
        fakeIdentityService.client_tenantid = randomTenant()
        fakeValkyrie.resetCounts()
    }

    private void getDevice() {
        def chain = deproxy.makeRequest(url: "$reposeEndpoint/resource/$fakeValkyrie.device_id",
            headers: ['content-type': 'application/json', 'X-Auth-Token': fakeIdentityService.client_token])
        assert chain.receivedResponse.code == '200'
        assert chain.handlings.size() == 1
    }

    def "authorizations are reused for the same device and token"() {
        given:
        fakeValkyrie.device_id = '520707'
        fakeValkyrie.device_perm = 'view_product'

        when:
        getDevice()

        then:
        fakeValkyrie.authorizationCount == 1

        when:
        getDevice()

        then:
        fakeValkyrie.authorizationCount == 1
    }

    def "the first request after the three-second cache timeout reauthorizes the device"() {
        given:
        fakeValkyrie.device_id = '520708'
        fakeValkyrie.device_perm = 'admin_product'

        when:
        getDevice()
        getDevice()

        then:
        fakeValkyrie.authorizationCount == 1
        new PollingConditions(initialDelay: 3, delay: 0.25, timeout: 10).eventually {
            getDevice()
            assert fakeValkyrie.authorizationCount == 2
        }
    }
}
