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
import spock.lang.Tag

@Tag("scaffold.category.Services")
class HttpClientServiceTest extends ReposeValveTest {
    def setupSpec() {
        deproxy = new Deproxy()
        deproxy.addEndpoint(properties.targetPort)
        def params = properties.defaultTemplateParams
        repose.configurationProvider.applyConfigs('common', params)
        repose.configurationProvider.applyConfigs('features/services/httpconnectionpool/common', params)
        repose.configurationProvider.applyConfigs('features/services/httpconnectionpool/withconfig', params)
        repose.start()
        waitUntilReadyToServiceRequests()
    }

    def "the connection pool sends all requests to the origin and only traces the marked request"() {
        given:
        def path = "/cluster/${UUID.randomUUID()}"

        when:
        def calls = ['before', 'traced', 'after'].collect { label ->
            def headers = label == 'traced' ? ['X-Trace-Request': 'true'] : [:]
            deproxy.makeRequest(url: reposeEndpoint, path: "$path/$label", headers: headers)
        }

        then:
        calls*.receivedResponse*.code == ['200', '200', '200']
        calls.every { it.handlings.size() == 1 }

        and:
        def logged = reposeLogSearch.searchByString("org[.]apache[.]http[.]wire .*GET $path/")
        logged.size() == 1
        logged.first().contains("GET $path/traced HTTP/")
    }
}
