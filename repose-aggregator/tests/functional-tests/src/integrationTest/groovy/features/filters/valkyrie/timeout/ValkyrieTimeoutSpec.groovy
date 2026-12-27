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
package features.filters.valkyrie.timeout

import features.filters.valkyrie.ValkyrieSpec
import org.rackspace.deproxy.MessageChain
import spock.lang.Shared

abstract class ValkyrieTimeoutSpec extends ValkyrieSpec {
    // A 3-second response distinguishes the named pool (1.5s) from the default pool (5s).
    @Shared protected int successDelay = 3000
    @Shared protected int timeoutDelay = 6500

    private MessageChain requestDevice(int delay) {
        fakeIdentityService.client_apikey = UUID.randomUUID().toString()
        fakeIdentityService.client_token = UUID.randomUUID().toString()
        fakeIdentityService.client_tenantid = randomTenant()
        fakeValkyrie.device_id = '520707'
        fakeValkyrie.device_perm = 'view_product'
        fakeValkyrie.sleeptime = delay

        deproxy.makeRequest(url: "$reposeEndpoint/resource/520707",
            headers: ['content-type': 'application/json', 'X-Auth-Token': fakeIdentityService.client_token])
    }

    def "a timely Valkyrie response allows the request through"() {
        when:
        def chain = requestDevice(successDelay)

        then:
        chain.receivedResponse.code == '200'
        chain.handlings.size() == 1
    }

    def "a Valkyrie read timeout stops the request before the origin"() {
        when:
        def chain = requestDevice(timeoutDelay)

        then:
        chain.receivedResponse.code == '502'
        chain.handlings.empty
        reposeLogSearch.awaitByString('Unable to communicate with Valkyrie: Read timed out')
        !reposeLogSearch.searchByString('NullPointerException')
    }
}
