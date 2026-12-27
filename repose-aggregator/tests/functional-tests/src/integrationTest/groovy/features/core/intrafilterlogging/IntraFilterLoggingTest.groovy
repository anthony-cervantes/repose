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
package features.core.intrafilterlogging

import groovy.json.JsonSlurper
import spock.lang.Tag
import org.openrepose.framework.test.ReposeValveTest
import org.openrepose.framework.test.mocks.MockIdentityV2Service
import org.openrepose.framework.test.mocks.MockIdentityV3Service
import org.rackspace.deproxy.Deproxy
import org.rackspace.deproxy.MessageChain
import org.rackspace.deproxy.Response
import spock.lang.Shared
import spock.lang.Unroll

import jakarta.ws.rs.core.HttpHeaders

import static jakarta.servlet.http.HttpServletResponse.SC_OK

@Tag("scaffold.category.Core")
class IntraFilterLoggingTest extends ReposeValveTest {
    @Shared
    MockIdentityV2Service fakeIdentityService
    @Shared
    MockIdentityV3Service fakeOpenstackService
    private static final String content = 'Lorem ipsum dolor sit amet, consectetur adipiscing elit. Morbi pretium non mi ac malesuada. Integer nec est turpis duis.'
    private static final String logPreStringRequest = 'TRACE intrafilter-logging.*Intrafilter Request Log.*"currentFilter":"'
    private static final String logPreStringResponse = 'TRACE intrafilter-logging.*Intrafilter Response Log.*"currentFilter":"'
    private static final List<String> configuredFilters = [
        'keystone-v2-basic-auth',
        'add-header',
        'keystone-v2',
        'openstack-identity-v3',
        'ip-user',
        'content-type-stripper',
        'header-user',
        'header-normalization',
        'header-translation',
        'merge-header',
        'slf4j-http-logging',
        'uri-user',
        'uri-normalization',
        'uri-stripper',
        'compression',
        'rate-limiting',
        'simple-rbac',
        'api-validator',
        'herp',
        'derp',
    ]
    private static final String logPostStringAny = '".*'

    def setup() {
        reposeLogSearch.cleanLog()
    }

    def setupSpec() {
        deproxy = new Deproxy()

        def params = properties.getDefaultTemplateParams()
        repose.configurationProvider.cleanConfigDirectory()
        repose.configurationProvider.applyConfigs('common', params)
        repose.configurationProvider.applyConfigs('features/core/intrafilterlogging', params)

        repose.start()

        deproxy.addEndpoint(properties.targetPort, 'origin service')
        fakeIdentityService = new MockIdentityV2Service(properties.identityPort, properties.targetPort)
        fakeIdentityService.checkTokenValid = true
        deproxy.addEndpoint(properties.identityPort, 'identity v2 service', null, fakeIdentityService.handler)
        fakeOpenstackService = new MockIdentityV3Service(properties.identityPort2, properties.targetPort)
        deproxy.addEndpoint(properties.identityPort2, 'identity v3 service', null, fakeOpenstackService.handler)

        repose.waitForNon500FromUrl(reposeEndpoint)
    }

    @Unroll
    def "verify intra filter log for current filter no longer have 'null' in the description (#size)"() {
        given: "a unique token"
        def client_token = UUID.randomUUID().toString()
        fakeIdentityService.client_token = client_token
        fakeOpenstackService.client_token = client_token
        def headers = [
            'x-roles'        : 'raxRolesDisabled',
            'X-Auth-Token'   : client_token,
            'X-Subject-Token': client_token,
        ]

        when: "a request with credentials is sent"
        MessageChain mc = deproxy.makeRequest(
            url: "$reposeEndpoint/test",
            method: 'GET',
            headers: headers + addHeader)

        then: "return with an OK (200) and it should reach the origin service"
        mc.receivedResponse.code as Integer == SC_OK
        mc.handlings.size() == 1

        and: "log at every filter on the request"
        eachFilterLog(logPreStringRequest, size) { filterName, json ->
            def headersSeen = new TreeSet<String>(String.CASE_INSENSITIVE_ORDER)
            headersSeen.addAll(json.headers.keySet())
            assert headersSeen.contains('X-Trans-ID')
            // The /test path uses the catch-all rule, which strips the token before the next filter.
            assert headersSeen.contains('X-Auth-Token') ==
                (configuredFilters.indexOf(filterName) <= configuredFilters.indexOf('header-normalization'))
            assertKeyValueMatch([
                'currentFilter': filterName,
                'httpMethod'   : 'GET',
                'requestURI'   : '/test',
                'requestBody'  : '',
            ], json)
        }

        and: "log at every filter on the response"
        eachFilterLog(logPreStringResponse, size) { filterName, json ->
            assertKeyValueMatch([
                'currentFilter'   : filterName,
                'responseBody'    : '',
                'httpResponseCode': SC_OK as String,
            ], json)
        }
        and: "log every filter-timing"
        def timings = reposeLogSearch.searchByString('TRACE filter-timing - Filter .* spent .*ms processing')
        configuredFilters.each { filterName ->
            assert timings.count { it.contains("Filter $filterName spent ") } == size
        }

        and: "no filter name has a null prefix"
        reposeLogSearch.searchByString("null-(${configuredFilters.join('|')})").isEmpty()
        and: "org.apache.http.wire should log"
        def wireSearch = reposeLogSearch.searchByString("org.apache.http.wire.*X-Auth-Token: $client_token")
        wireSearch.isEmpty() == (size == 0)

        where:
        addHeader                   || size
        []                          || 0
        ['x-trace-request': 'true'] || 1
    }

    @Unroll
    def "verify origin receives request body from client and that it is properly logged (#size)"() {
        given: "a unique token"
        def client_token = UUID.randomUUID().toString()
        fakeIdentityService.client_token = client_token
        fakeOpenstackService.client_token = client_token
        def headers = [
            'x-roles'        : 'raxRolesDisabled',
            'X-Auth-Token'   : client_token,
            'X-Subject-Token': client_token,
        ]

        when: "a request with credentials and body content is sent"
        MessageChain mc = deproxy.makeRequest(
            url: "$reposeEndpoint/test",
            method: 'POST',
            headers: headers + addHeader,
            requestBody: content)

        then: "return with an OK (200) and it should reach the origin service"
        mc.receivedResponse.code as Integer == SC_OK
        mc.handlings.size() == 1

        and: "origin service should receive the full body"
        mc.handlings.first().request.body == content

        and: "log at every filter on the request"
        eachFilterLog(logPreStringRequest, size) { filterName, json ->
            assertKeyValueMatch([
                'currentFilter': filterName,
                'httpMethod'   : 'POST',
                'requestURI'   : '/test',
                'requestBody'  : content,
            ], json)
        }

        where:
        addHeader                   || size
        []                          || 0
        ['X-Trace-Request': 'true'] || 1
    }

    @Unroll
    def "verify client gets the response body from the origin and that it is properly logged (#size)"() {
        given: "a unique token"
        def client_token = UUID.randomUUID().toString()
        fakeIdentityService.client_token = client_token
        fakeOpenstackService.client_token = client_token
        def headers = [
            'x-roles'        : 'raxRolesDisabled',
            'X-Auth-Token'   : client_token,
            'X-Subject-Token': client_token,
        ]

        when: "a request with credentials is sent"
        MessageChain mc = deproxy.makeRequest(
            url: "$reposeEndpoint/test",
            method: 'GET',
            headers: headers + addHeader,
            defaultHandler: { new Response(SC_OK, 'OK', [], content) })

        then: "return with an OK (200) and it should reach the origin service"
        mc.receivedResponse.code as Integer == SC_OK
        mc.handlings.size() == 1

        and: "log at every filter on the response"
        eachFilterLog(logPreStringResponse, size) { filterName, json ->
            assertKeyValueMatch([
                'currentFilter'   : filterName,
                'responseBody'    : content,
                'httpResponseCode': SC_OK as String,
            ], json)
        }

        and: "client should receive the full body"
        mc.receivedResponse.body == content

        where:
        addHeader                   || size
        []                          || 0
        ['x-tRACE-rEQUEST': 'true'] || 1
    }

    def "ensure that intrafilter logging isn't munching the x-pp-user headers"() {
        given: "a unique token"
        def client_token = UUID.randomUUID().toString()
        fakeIdentityService.client_token = client_token
        fakeOpenstackService.client_token = client_token
        def headers = [
            'x-roles'        : 'raxRolesDisabled',
            'X-Auth-Token'   : client_token,
            'X-Subject-Token': client_token,
            'x-pp-user'      : 'Developers;q=1.0 , Secure Developers;q=0.9 , service:admin-role1 , member',
            'X-TRACE-REQUEST': 'true',
        ]

        when: "a request with multiple x-pp-user headers"
        MessageChain mc = deproxy.makeRequest(
            url: "$reposeEndpoint/test",
            method: 'GET',
            headers: headers,
            defaultHandler: {
                new Response(
                    SC_OK,
                    'OK',
                    [
                        (HttpHeaders.CONTENT_TYPE): 'application/json',
                        'x-pp-user'               : 'one,two,three',
                    ],
                    /"{"response": "amazing"}"/)
            })

        then: "return with an OK (200) and it should reach the origin service"
        mc.receivedResponse.code as Integer == SC_OK
        mc.handlings.size() == 1

        and: "make sure that we didn't clobber the x-pp-user header entries in the log output"
        def jsonReq = convertToJson(reposeLogSearch.searchByString(logPreStringRequest)[0])
        jsonReq.headers.'x-pp-user'.split(',').size() == 4

        and: "verify the response while we're at it"
        def jsonRes = convertToJson(reposeLogSearch.searchByString(logPreStringResponse)[0])
        jsonRes.headers.'x-pp-user'.split(',').size() == 3
    }

    def "verify log all groups to x-pp-groups from translation filter going into echo filter"() {
        given: "a unique token"
        def client_token = UUID.randomUUID().toString()
        fakeIdentityService.with {
            client_tenantid = "mytenant"
            client_tenantname = "mytenantname"
        }
        fakeIdentityService.client_token = client_token
        fakeOpenstackService.client_token = client_token
        def headers = [
            'X-Auth-Token'   : client_token,
            'X-Subject-Token': client_token,
            'x-roles'        : 'raxRolesDisabled',
            'X-Roles'        : 'test',
            'X-ROLES'        : 'user',
            "x-pp-groups"    : 'Repose_test_group',
            'X-TRACE-REQUEST': 'true',
        ]

        when: "a request with credentials is sent"
        MessageChain mc = deproxy.makeRequest(
            url: "$reposeEndpoint/test",
            method: 'GET',
            headers: headers)

        then: "return with an OK (200) and it should reach the origin service"
        mc.receivedResponse.code as Integer == SC_OK
        mc.handlings.size() == 1

        and: "the log should contain all the roles and groups"
        def logSearch = reposeLogSearch.searchByString("${logPreStringRequest}derp$logPostStringAny")
        assert logSearch.size() == 1
        def json = convertToJson(logSearch[0])
        json.headers["x-roles"].toString().contains("test")
        json.headers["x-roles"].toString().contains("user")
        json.headers["x-roles"].toString().contains("compute:admin")
        json.headers["x-roles"].toString().contains("object-store:admin")
        json.headers["x-roles"].toString().contains("service:admin-role1")
        json.headers["x-pp-groups"].toString().contains("Repose_test_group")
        json.headers["x-pp-groups"].toString().contains("0")
    }

    private static convertToJson(String searchString) {
        def searchJson = searchString.substring(searchString.indexOf('{"preamble"'))
        def slurper = new JsonSlurper()
        slurper.parseText(searchJson)
    }

    private void eachFilterLog(String prefix, int expected, Closure check) {
        def logs = reposeLogSearch.searchByString(prefix).collect { convertToJson(it) }.groupBy { it.currentFilter }
        configuredFilters.each { name ->
            def entries = logs[name] ?: []
            assert entries.size() == expected
            entries.each { check(name, it) }
        }
    }

    private static assertKeyValueMatch(Map headers, Object jsonObject) {
        headers.each {
            key, value ->
                assert jsonObject."$key" == value
        }
    }
}
