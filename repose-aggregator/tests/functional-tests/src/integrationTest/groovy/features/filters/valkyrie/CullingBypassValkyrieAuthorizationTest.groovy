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
import org.rackspace.deproxy.Response
import spock.lang.Unroll

@Tag("scaffold.category.Filters")
class CullingBypassValkyrieAuthorizationTest extends ValkyrieCollectionSpec {
    def setupSpec() {
        startValkyrie('valkyrie', 'valkyrie/bypassvalkyrie', 'valkyrie/bypassvalkyrie/withculling')
    }

    def setup() {
        fakeIdentityService.resetDefaultParameters()
    }

    @Unroll("permission: #permission for #method with tenant: #tenantID and deviceIDs: #deviceID, #deviceID2 should return a #responseCode")
    def "Test get match resource list"() {
        given: "a user defined in Identity"
        fakeIdentityService.with {
            client_token = UUID.randomUUID().toString()
            client_tenantid = tenantID
        }

        and: "permissions defined in Valkyrie"
        fakeValkyrie.with {
            device_id = deviceID
            device_id2 = deviceID2
            device_perm = permission
        }

        and: "a JSON Response from origin service"
        def jsonResp = { request -> return new Response(200, "OK", ["content-type": "application/json"], DEVICES) }

        when: "a request is made against a device with Valkyrie set permissions"
        MessageChain mc = deproxy.makeRequest(url: reposeEndpoint + "/resources", method: method,
                headers: [
                        'content-type': 'application/json',
                        'X-Auth-Token': fakeIdentityService.client_token,
                        'x-contact-id': '123456'
                ],
                defaultHandler: jsonResp
        )

        then: "check response"
        mc.handlings.size() == 1
        mc.receivedResponse.code == responseCode
        def slurper = new JsonSlurper()
        def result = slurper.parseText(mc.receivedResponse.body as String)
        result.values.size() == size
        result.metadata.count == size

        //**This for tracing header on failed response REP-2147
        mc.receivedResponse.headers.contains("x-trans-id")
        //**This part for tracing header test REP-1704**
        // any requests send to identity also include tracing header
        mc.orphanedHandlings.each {
            e -> assert e.request.headers.contains("x-trans-id")
        }

        where:
        method | tenantID       | deviceID | deviceID2 | permission     | responseCode | size
        "GET"  | randomTenant() | "520707" | "511123"  | "view_product" | "200"        | 1
        "GET"  | randomTenant() | "520708" | "511123"  | "view_product" | "200"        | 1
        "GET"  | randomTenant() | "520707" | "520708"  | "view_product" | "200"        | 2
        "GET"  | randomTenant() | "520705" | "520706"  | "view_product" | "200"        | 0
    }

    def "Test missing tenantid"() {
        given: "a user defined in Identity"
        fakeIdentityService.with {
            client_token = UUID.randomUUID().toString()
            client_tenantid = ""
        }

        and: "permissions defined in Valkyrie"
        fakeValkyrie.with {
            device_id = "520707"
            device_id2 = "520708"
            device_perm = "view_product"
        }

        and: "a JSON Response from origin service"
        def jsonResp = { request -> return new Response(200, "OK", ["content-type": "application/json"], DEVICES) }

        when: "a request is made against a device with Valkyrie set permissions"
        MessageChain mc = deproxy.makeRequest(url: reposeEndpoint + "/resources", method: "GET",
                headers: [
                        'content-type': 'application/json',
                        'X-Auth-Token': fakeIdentityService.client_token,
                        'x-contact-id': '123456'
                ],
                defaultHandler: jsonResp
        )

        then:
        mc.receivedResponse.code == "401"
    }

    // pre-authorized-roles have been config should be bypassed valkyrie authorization
    // Just a pass through but not actual talk nor get any response from valkyrie
    def "Bypass Valkyrie authorization on Culling"() {
        given: "a list permission devices defined in Valkyrie token without tenantid associated with"
        fakeIdentityService.with {
            client_token = "rackerSSO"
            service_admin_role = "racker"
            client_userid = "rackerSSOUsername"
        }

        and: "permissions defined in Valkyrie"
        fakeValkyrie.with {
            device_id = "520707"
            device_id2 = "520708"
            device_perm = "view_product"
        }

        and: "a JSON Response from origin service"
        def jsonResp = { request -> return new Response(200, "OK", ["content-type": "application/json"], DEVICES) }

        when: "a request is made against a device with Valkyrie set permissions"
        MessageChain mc = deproxy.makeRequest(url: reposeEndpoint + "/resources", method: "GET",
                headers: [
                        'content-type': 'application/json',
                        'X-Auth-Token': fakeIdentityService.client_token,
                ],
                defaultHandler: jsonResp
        )

        then: "check response"
        mc.receivedResponse.code == "200"
        // verify not interact with valkyrie
        mc.orphanedHandlings.each {
            e -> assert !e.request.path.contains("/resources")
        }

    }
}
