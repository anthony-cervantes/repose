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
package features.filters.ratelimiting

import org.openrepose.framework.test.ReposeValveTest
import org.rackspace.deproxy.Deproxy
import spock.lang.Tag

@Tag("scaffold.category.Filters")
class RateLimitingWUriEncodingTest extends ReposeValveTest {
    def setupSpec() {
        deproxy = new Deproxy()
        deproxy.addEndpoint(properties.targetPort)
        def params = properties.defaultTemplateParams
        repose.configurationProvider.applyConfigs('common', params)
        repose.configurationProvider.applyConfigs('features/filters/ratelimiting/uriencoding', params)
        repose.start()
        repose.waitForNon500FromUrl(reposeEndpoint)
    }

    def "#method #uri counts against #group and returns #status"() {
        given:
        def headers = ['X-PP-User': 'user1', 'X-PP-Groups': group]

        when:
        def call = deproxy.makeRequest(url: "$reposeEndpoint$uri", method: method, headers: headers)

        then:
        call.receivedResponse.code == status
        call.handlings.size() == (status == '200' ? 1 : 0)

        where:
        // Requests are ordered to fill each bucket before checking the next equivalent URI.
        uri                                   | status | method  | group
        '/servers/abc/instances/123'          | '200' | 'GET'   | 'test1'
        '/servers/abc/instances/%31%32%33'    | '200' | 'GET'   | 'test1'
        '/servers/abc/instances%2F123'        | '200' | 'GET'   | 'test1'
        '/servers/abc/instances/123'          | '413' | 'GET'   | 'test1'
        '/objects/jkl/things/123'             | '200' | 'GET'   | 'test2'
        '/objects/%6a%6b%6c/things/%31%32%33' | '200' | 'GET'   | 'test2'
        '/objects/%6A%6B%6C/things/%31%32%33' | '200' | 'GET'   | 'test2'
        '/objects/jkl/things/123'             | '413' | 'GET'   | 'test2'
        '/method/jkl/test/123'                | '200' | 'GET'   | 'test3'
        '/method/%6a%6b%6c/test/%31%32%33'    | '200' | 'GET'   | 'test3'
        '/method/%6A%6B%6C/test/%31%32%33'    | '200' | 'GET'   | 'test3'
        '/method/jkl/test/123'                | '200' | 'PATCH' | 'test3'
        '/method/%6a%6b%6c/test/%31%32%33'    | '413' | 'GET'   | 'test3'
        '/method/%6A%6B%6C/test/123'          | '200' | 'PATCH' | 'test3'
    }
}
