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
package features.filters.derp

import org.joda.time.DateTime
import spock.lang.Tag

import static jakarta.servlet.http.HttpServletResponse.*

@Tag("scaffold.category.Filters")
class DerpAndDelegableQuality extends DelegatedResponseSpec {
    def setupSpec() {
        startWithDelegation('delegableQuality')
    }

    def "select #responseCode by quality for #method #path with roles #roles"() {
        given:
        fakeIdentityService.with {
            client_token = ""
            tokenExpiresAt = DateTime.now().plusDays(1)
            service_admin_role = "non-admin"
        }
        Map<String, String> headers = ["X-Roles"     : roles,
                                       "Content-Type": "application/xml",
                                       "X-Auth-Token": fakeIdentityService.client_token]

        when: "User passes a request through repose with authN and apiValidator delegable"
        def chain = deproxy.makeRequest(
            url: "$reposeEndpoint/$path",
            method: method,
            headers: headers)

        then:
        verifyDelegation(chain, responseCode, message)

        where:
        method   | path           | roles                 | responseCode          | message
        "GET"    | "servers/"     | "raxRole"             | SC_FORBIDDEN          | "forbidden"
        "GET"    | "servers/"     | "raxRole, a:observer" | SC_UNAUTHORIZED       | "X-Auth-Token header not found"
        "POST"   | "servers/1235" | "raxRole, a:observer" | SC_NOT_FOUND          | "Resource not found"
        "PUT"    | "servers/"     | "raxRole, a:admin"    | SC_METHOD_NOT_ALLOWED | "Bad method"
        "DELETE" | "servers/test" | "raxRole, a:observer" | SC_NOT_FOUND          | "Resource not found"
        "GET"    | "get/"         | "raxRole"             | SC_NOT_FOUND          | "Resource not found"
    }
}
