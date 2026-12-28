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
package features.recipes.tenantcullingrbac

import spock.lang.Tag
import org.openrepose.framework.test.ReposeValveTest
import org.openrepose.framework.test.mocks.MockIdentityV2Service
import org.rackspace.deproxy.Deproxy
import org.rackspace.deproxy.Header
import org.rackspace.deproxy.MessageChain
import org.rackspace.deproxy.Request
import org.rackspace.deproxy.Response
import spock.lang.Shared

import static jakarta.servlet.http.HttpServletResponse.SC_OK
import static jakarta.ws.rs.core.HttpHeaders.CONTENT_TYPE
import static jakarta.ws.rs.core.MediaType.APPLICATION_JSON

@Tag("scaffold.category.Recipe")
class TenantCullingRBACRecipeTest extends ReposeValveTest {
    @Shared
    MockIdentityV2Service fakeIdentityService

    def setupSpec() {
        fakeIdentityService = new MockIdentityV2Service(properties.identityPort, properties.targetPort)

        deproxy = new Deproxy()
        deproxy.addEndpoint(port: properties.identityPort, name: 'identity service', defaultHandler: fakeIdentityService.handler)
        deproxy.addEndpoint(properties.targetPort, 'origin service')

        def params = properties.defaultTemplateParams
        repose.configurationProvider.applyConfigs('common', params)
        repose.configurationProvider.applyConfigs('features/recipes/tenantcullingrbac/common', params)
        repose.start()
    }

    def setup() {
        fakeIdentityService.resetDefaultParameters()
        fakeIdentityService.resetCounts()
        fakeIdentityService.resetHandlers()
        fakeIdentityService.tokenExpiresAt = null
        fakeIdentityService.checkTokenValid = false

        // Each case must bypass the token cache.
        fakeIdentityService.client_token = UUID.randomUUID().toString()
    }

    private MessageChain send(String method, String path, List<Header> extra = []) {
        def token = new Header('X-Auth-Token', fakeIdentityService.client_token)
        deproxy.makeRequest(url: reposeEndpoint, method: method, path: path, headers: [token] + extra)
    }

    private static void verifyAccess(MessageChain chain, int status) {
        assert chain.receivedResponse.code as int == status
        assert chain.handlings.size() == (status == SC_OK ? 1 : 0)
    }

    private static List<String> values(MessageChain chain, String name) {
        // Key set iteration order can vary. Sorting still catches missing and duplicate values.
        chain.handlings[0].request.headers.findAll(name).collectMany { it.split(',').toList() }.sort()
    }

    def "only the tenant for the role granting access is forwarded"() {
        given:
        fakeIdentityService.validateTokenHandler = createValidateTokenHandler(
            roles: [[name: 'an:admin', tenantId: 'admin-tenant-id'], [name: 'a:chump', tenantId: 'chump-id']]
        )

        when:
        def chain = send('POST', "/realistic/${fakeIdentityService.client_tenantid}")

        then:
        verifyAccess(chain, SC_OK)
        values(chain, 'X-Relevant-Roles') == ['an:admin']
        values(chain, 'X-Tenant-Id') == ['admin-tenant-id']
        values(chain, 'X-Tenant-Name') == [fakeIdentityService.client_tenantid]
        values(chain, 'X-Roles') == ['a:chump', 'an:admin']
    }

    def "#method #path with the #role role returns #expectedStatus"() {
        given:
        fakeIdentityService.validateTokenHandler = createValidateTokenHandler(roles: [[name: role]])

        when:
        def chain = send(method, path)

        then:
        verifyAccess(chain, expectedStatus)

        where:
        role   | method   | path          | expectedStatus
        'get'  | 'GET'    | '/access'     | 200
        'get'  | 'POST'   | '/access'     | 403
        'get'  | 'DELETE' | '/access'     | 405
        'post' | 'GET'    | '/access'     | 403
        'post' | 'POST'   | '/access'     | 200
        'post' | 'DELETE' | '/access'     | 405
        'get'  | 'GET'    | '/access/dne' | 404
        'get'  | 'POST'   | '/access/dne' | 404
        'get'  | 'DELETE' | '/access/dne' | 404
        'post' | 'GET'    | '/access/dne' | 404
        'post' | 'POST'   | '/access/dne' | 404
        'post' | 'DELETE' | '/access/dne' | 404
    }

    private static List roleVariants(String name) {
        [[], [[name: name]], [[name: name, tenantId: name + '-ten-id']]]
    }

    private static List cullingCases() {
        // Both get and admin grant access. The extra foo role never does.
        [roleVariants('get'), roleVariants('admin'), roleVariants('foo'), [null, 'def-ten-id']].combinations()
            .findAll { get, admin, other, tenant -> get || admin }
            .collect { get, admin, other, tenant -> [get + admin + other, tenant, get + admin] }
    }

    def "tenant culling with roles #userRoles and default tenant #defaultTenantId"() {
        given:
        fakeIdentityService.validateTokenHandler = createValidateTokenHandler(tenantId: defaultTenantId, roles: userRoles)

        when:
        def chain = send('GET', '/culling')

        then:
        verifyAccess(chain, SC_OK)
        values(chain, 'X-Tenant-Id') == (relevantRoles*.tenantId - null).sort()
        values(chain, 'X-Tenant-Name') == [defaultTenantId] - null
        values(chain, 'X-Relevant-Roles') == relevantRoles*.name.sort()
        values(chain, 'X-Roles') == userRoles*.name.sort()

        where:
        [userRoles, defaultTenantId, relevantRoles] << cullingCases()
    }

    def "client header #headerName is #behavior before reaching the origin"() {
        given:
        fakeIdentityService.validateTokenHandler = createValidateTokenHandler(
            tenantId: null, roles: [[name: 'test-role']], region: 'test-region'
        )

        when:
        def chain = send('GET', '/open', providedValues.collect { new Header(headerName, it) })

        then:
        verifyAccess(chain, SC_OK)
        chain.handlings[0].request.headers.findAll(headerName) == expectedValues

        where:
        headerName             | behavior   | providedValues  | expectedValues
        'X-Authorization'      | 'replaced' | ['Banana']      | ['Proxy']
        'X-Identity-Status'    | 'removed'  | ['Apple']       | []
        'X-User-Name'          | 'replaced' | ['Pear']        | [fakeIdentityService.client_username]
        'X-User-ID'            | 'replaced' | ['Peach']       | [fakeIdentityService.client_userid]
        'X-Authenticated-By'   | 'removed'  | ['Grape']       | []
        'X-Roles'              | 'replaced' | ['Dragonfruit'] | ['test-role']
        'X-PP-User'            | 'replaced' | ['Pineapple']   | [fakeIdentityService.client_username]
        'X-PP-Groups'          | 'replaced' | ['Strawberry']  | []
        'X-Catalog'            | 'removed'  | ['Orange']      | []
        'X-Impersonator-ID'    | 'removed'  | ['Cherry']      | []
        'X-Impersonator-Name'  | 'removed'  | ['Kiwi']        | []
        'X-Impersonator-Roles' | 'removed'  | ['Mango']       | []
        'X-Contact-ID'         | 'removed'  | ['Watermelon']  | []
        'X-Default-Region'     | 'replaced' | ['Lemon']       | ['test-region']
        'X-Tenant-ID'          | 'removed'  | ['Papaya']      | []
        'X-Tenant-Name'        | 'removed'  | ['Apricot']     | []
        'X-Relevant-Roles'     | 'removed'  | ['Cranberry']   | []
    }

    def "the client value of #headerName is overridden at the origin"() {
        when:
        def chain = send('GET', '/open', [new Header(headerName, 'untrusted')])

        then:
        verifyAccess(chain, SC_OK)
        def forwarded = chain.handlings[0].request.headers.findAll(headerName)
        forwarded.size() == 1
        forwarded.first() ==~ pattern

        where:
        headerName         | pattern
        'X-Auth-Token-Key' | /IDENTITY:V2:TOKEN:.+/
        'X-Token-Expires'  | /\w+, \d.*/
    }

    Closure<Response> createValidateTokenHandler(Map params = [:]) {
        { String tokenId, String tenantId, Request request ->
            def headers = [(CONTENT_TYPE): APPLICATION_JSON]
            def body = fakeIdentityService.createAccessJsonWithValues(params)
            new Response(SC_OK, null, headers, body)
        }
    }
}
