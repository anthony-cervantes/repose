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
package features.services.httpconnectionpool

import org.openrepose.framework.test.ReposeValveTest
import org.rackspace.deproxy.Deproxy

class HttpClientServiceGoodProxyTest extends ReposeValveTest {
    def setupSpec() {
        deproxy = new Deproxy()
        deproxy.addEndpoint(properties.targetPort, 'origin')
        deproxy.addEndpoint(properties.identityPort, 'identity')
        deproxy.addEndpoint(properties.targetPort2, 'proxy')

        def params = properties.defaultTemplateParams
        repose.configurationProvider.applyConfigs('common', params)
        repose.configurationProvider.applyConfigs('features/services/httpconnectionpool/proxy/good', params)
        repose.start()
    }

    def "the identity request for #path goes only to the configured proxy"() {
        given:
        def credentials = Base64.encoder.encodeToString('username:password'.bytes)

        when:
        def chain = deproxy.makeRequest(url: reposeEndpoint, path: path, headers: [Authorization: "Basic $credentials"])

        then:
        chain.handlings.empty
        chain.orphanedHandlings*.endpoint*.name == ['proxy']

        where:
        // Both forms have an explicit port. The portless pools are validated at startup.
        path << ['/one', '/three']
    }
}
