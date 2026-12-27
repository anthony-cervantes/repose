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
package features.core.connectionframework

import org.apache.commons.lang3.StringUtils
import spock.lang.Tag
import org.openrepose.framework.test.ReposeValveTest
import org.rackspace.deproxy.Deproxy

@Tag("scaffold.category.Core")
class ConnectionFrameworkTest extends ReposeValveTest {

    def setupSpec() {
        deproxy = new Deproxy()
        deproxy.addEndpoint(properties.targetPort)

        def params = properties.getDefaultTemplateParams()
        repose.configurationProvider.applyConfigs("common", params)
        repose.configurationProvider.applyConfigs("features/core/connectionframework", params)
        repose.start()

        waitUntilReadyToServiceRequests()
    }

    def "forward the Accept header when its value is #accept"() {
        given:
        def headers = ['Host': "localhost:$properties.reposePort", 'User-Agent': deproxy.VERSION_STRING]
        if (accept != null) headers.Accept = accept

        when:
        def chain = deproxy.makeRequest(url: reposeEndpoint + '/', headers: headers, addDefaultHeaders: false)

        then:
        chain.handlings.size() == 1
        def forwarded = chain.handlings.first().request.headers
        if (accept == null) {
            assert !forwarded.contains('accept')
        } else if (accept.empty) {
            assert StringUtils.isBlank(forwarded.getFirstValue('accept'))
        } else {
            assert forwarded.getFirstValue('accept') == accept
        }

        where:
        accept << [null, '', '*/*', 'text/*', 'text/plain']
    }
}
