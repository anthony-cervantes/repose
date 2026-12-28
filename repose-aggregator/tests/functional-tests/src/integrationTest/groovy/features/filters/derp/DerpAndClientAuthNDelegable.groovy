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
import org.rackspace.deproxy.Response
import spock.lang.Tag

import static jakarta.servlet.http.HttpServletResponse.*

@Tag("scaffold.category.Filters")
class DerpAndClientAuthNDelegable extends DelegatedResponseSpec {
    def setupSpec() {
        startWithDelegation('keystonev2')
    }

    def "reject a missing token for tenant #requestTenant"() {
        given:
        fakeIdentityService.with {
            client_token = ""
            tokenExpiresAt = DateTime.now().plusDays(1)
            client_tenantid = responseTenant
            client_userid = requestTenant
            service_admin_role = serviceAdminRole
        }

        when:
        def chain = deproxy.makeRequest(
            url: "$reposeEndpoint/servers/$requestTenant",
            method: 'GET',
            headers: ['content-type': 'application/json', 'X-Auth-Token': fakeIdentityService.client_token])

        then:
        verifyDelegation(chain, SC_UNAUTHORIZED, "X-Auth-Token header not found")

        where:
        requestTenant | responseTenant | serviceAdminRole
        506           | 506            | "not-admin"
        ""            | 512            | "not-admin"
    }

    def "map identity status #authRespCode to #responseCode"() {
        given:
        fakeIdentityService.with {
            client_token = UUID.randomUUID().toString()
            tokenExpiresAt = DateTime.now().plusDays(1)
        }

        fakeIdentityService.validateTokenHandler = {
            tokenId, tenantid, request ->
                new Response(authRespCode)
        }

        when: "User passes a request through repose expire/invalid token"
        def chain = deproxy.makeRequest(
            url: "$reposeEndpoint/servers/1234",
            method: 'GET',
            headers: ['content-type': 'application/json', 'X-Auth-Token': fakeIdentityService.client_token])

        then:
        verifyDelegation(chain, responseCode, message)

        where:
        authRespCode | responseCode             | message
        404          | SC_UNAUTHORIZED          | "Resource not found for validate token request"
        401          | SC_INTERNAL_SERVER_ERROR | "Admin token unauthorized to make validate token request"
    }
}
