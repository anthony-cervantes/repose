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
package features.filters.valkyrie

import groovy.json.JsonSlurper
import spock.lang.Tag
import org.rackspace.deproxy.MessageChain

import static java.nio.charset.StandardCharsets.UTF_8
import static org.openrepose.commons.utils.http.OpenStackServiceHeader.ROLES
import static org.openrepose.commons.utils.http.OpenStackServiceHeader.TENANT_ROLES_MAP

@Tag("scaffold.category.Filters")
class TranslatePermissionsToRolesTest extends ValkyrieSpec {
    def setupSpec() {
        startValkyrie('valkyrie', 'valkyrie/translatepermissionstoroles')
    }

    def "Get Account level permissions and translate to roles"() {
        given:
        fakeIdentityService.with {
            client_apikey = UUID.randomUUID().toString()
            client_token = UUID.randomUUID().toString()
            client_tenantid = tenantID
        }
        fakeValkyrie.with {
            account_perm = "test_perm"
        }

        and: "Valkyrie user permissions"
        def permissions = [
            "test_perm",
            "upgrade_account",
            "edit_ticket",
            "edit_domain",
            "manage_users",
            "view_domain",
            "view_reports"
        ]

        when: "a request is made against a device with Valkyrie set permissions"
        MessageChain mc = deproxy.makeRequest(url: reposeEndpoint + "/account/permissions", method: method,
            headers: [
                'content-type': 'application/json',
                'X-Auth-Token': fakeIdentityService.client_token,
            ]
        )

        then: "the response has the expected response code"
        mc.receivedResponse.code == responseCode

        and: "the tracing header is sent on all requests"
        mc.receivedResponse.headers.contains("x-trans-id")
        mc.orphanedHandlings.each {
            e -> assert e.request.headers.contains("x-trans-id")
        }

        when: "headers are parsed at the origin service"
        def roles = mc.handlings[0].request.headers.findAll(ROLES)
        def tenantToRolesHeader = mc.handlings[0].request.headers.getFirstValue(TENANT_ROLES_MAP)
        def tenantToRoles = new JsonSlurper().parseText(new String(Base64.decoder.decode(tenantToRolesHeader), UTF_8))

        and: "the roles are scoped to those associated with the requested tenant"
        def tenantScopedRoles = tenantToRoles[tenantID] as List

        then: "permissions are added to the request as roles"
        roles.containsAll(permissions)
        tenantScopedRoles.containsAll(permissions)

        where:
        method | tenantID       | responseCode
        "GET"  | randomTenant() | "200"
    }

    def "Missing tenant id" () {
        given:
        fakeIdentityService.with {
            client_apikey = UUID.randomUUID().toString()
            client_token = UUID.randomUUID().toString()
            client_tenantid = ""
        }

        when: "a request is made against a device with Valkyrie set permissions"
        MessageChain mc = deproxy.makeRequest(url: reposeEndpoint + "/account/permissions", method: "GET",
                headers: [
                        'content-type': 'application/json',
                        'X-Auth-Token': fakeIdentityService.client_token,
                ]
        )

        then:
        mc.receivedResponse.code == "401"
    }
}
