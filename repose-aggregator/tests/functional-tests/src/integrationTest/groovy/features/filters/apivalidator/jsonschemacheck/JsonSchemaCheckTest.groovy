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
package features.filters.apivalidator.jsonschemacheck

import spock.lang.Tag
import org.openrepose.framework.test.ReposeValveTest
import org.rackspace.deproxy.Deproxy
import spock.lang.Unroll

import static jakarta.servlet.http.HttpServletResponse.*

@Tag("scaffold.category.XmlParsing")
class JsonSchemaCheckTest extends ReposeValveTest {

    def setupSpec() {
        deproxy = new Deproxy()
        deproxy.addEndpoint(properties.targetPort)

        def params = properties.getDefaultTemplateParams()
        repose.configurationProvider.applyConfigs("common", params)
        repose.configurationProvider.applyConfigs("features/filters/apivalidator/jsonschemacheck", params)
        repose.start()
        repose.waitForNon500FromUrl(reposeEndpoint)
    }

    private static final String VALID_JSON = '{"firstName":"Test","lastName":"Repose","age":100}'

    @Unroll
    def "#method #path returns #status"() {
        when:
        def chain = request(method, path, json)

        then:
        chain.receivedResponse.code as Integer == status
        chain.handlings.size() == (status == SC_OK ? 1 : 0)

        where:
        method | path                 | json                                | status
        'PUT'  | '/path/to/test'      | VALID_JSON                          | SC_OK
        'PUT'  | '/path/to/something' | VALID_JSON                          | SC_NOT_FOUND
        'POST' | '/path/to/post'      | '{"name":"Test Repose","age":100}' | SC_OK
        'PUT'  | '/path/to/post'      | VALID_JSON                          | SC_METHOD_NOT_ALLOWED
        'POST' | '/path/to/test'      | VALID_JSON                          | SC_METHOD_NOT_ALLOWED
        'GET'  | '/path/to/post'      | VALID_JSON                          | SC_METHOD_NOT_ALLOWED
        'GET'  | '/path/to/test'      | VALID_JSON                          | SC_METHOD_NOT_ALLOWED
    }

    def "an incorrectly cased firstName is rejected before reaching the origin"() {
        when:
        def chain = request('PUT', '/path/to/test', '{"firstname":"Test","lastName":"Repose","age":100}')

        then:
        chain.receivedResponse.code as Integer == SC_BAD_REQUEST
        chain.handlings.empty
        chain.receivedResponse.body.toString() == 'Bad Content: object has missing required properties (["firstName"])'
    }

    private def request(String method, String path, String body) {
        deproxy.makeRequest(
            url: reposeEndpoint + path,
            method: method,
            headers: [
                'Accept'      : 'application/json',
                'Content-Type': 'application/json',
                'Host'        : 'localhost',
                'User-Agent'  : 'gdeproxy',
                'x-roles'     : 'group1'
            ],
            requestBody: body
        )
    }
}
