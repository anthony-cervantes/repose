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

@Tag("scaffold.category.Core")
class RedirectKeepQueryParamsTest extends HeaderHandlingSpec {
    def "redirect preserves the query string from #path"() {
        given:
        def location = reposeEndpoint + target

        when:
        def result = deproxy.makeRequest(url: reposeEndpoint + path, defaultHandler: {
            new Response(302, null, ['Content-Length': '0', 'Location': location])
        })

        then:
        result.handlings.size() == 1
        result.receivedResponse.code == '302'
        result.receivedResponse.headers.getFirstValue('Location') == location

        where:
        path                 | target
        '/test?query=info'   | '/test/test?query=info'
        '/details?query=all' | '/details/details?query=all'
    }
}
