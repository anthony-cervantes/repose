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
package features.core.headers

import org.rackspace.deproxy.Response
import spock.lang.Tag

import static jakarta.servlet.http.HttpServletResponse.SC_OK
import static org.springframework.http.HttpHeaders.SERVER

@Tag("scaffold.category.Core")
class ServerHeaderTest extends HeaderHandlingSpec {
    def "the proxy omits the origin Server field"() {
        when:
        def chain = deproxy.makeRequest(url: reposeEndpoint, defaultHandler: {
            new Response(SC_OK, null, value == null ? [:] : [(SERVER): value])
        })

        then:
        chain.receivedResponse.code.toInteger() == SC_OK
        chain.handlings.size() == 1
        chain.receivedResponse.headers.getCountByName(SERVER) == 0

        where:
        value << [null, 'OriginServiceHeader', 'ServerSoft/1.2.3 libwww/9.53.7b2 (comment, comment, comment)']
    }

    def "the response includes the Server field set by the add-header filter"() {
        when:
        def chain = deproxy.makeRequest(url: "$reposeEndpoint/add/server/header")

        then:
        chain.receivedResponse.code.toInteger() == SC_OK
        chain.handlings.size() == 1
        chain.receivedResponse.headers.findAll(SERVER) == ['FooServer 1.0']
    }
}
