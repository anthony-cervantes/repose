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
package features.filters.keystonev2.authorizationonly.serviceresponse

import org.joda.time.DateTime
import org.openrepose.framework.test.ReposeValveTest
import org.openrepose.framework.test.mocks.MockIdentityV2Service
import org.rackspace.deproxy.Deproxy
import org.rackspace.deproxy.MessageChain
import org.rackspace.deproxy.Response
import spock.lang.Shared
import spock.lang.Tag

@Tag("scaffold.category.Identity")
class ClientAuthZDelegatingTest extends ReposeValveTest {
    @Shared MockIdentityV2Service identity

    def setupSpec() {
        def params = properties.defaultTemplateParams
        def base = 'features/filters/keystonev2'
        for (dir in ['common', "$base/common", "$base/authorizationonly/common", "$base/authorizationonly/delegating"]) {
            repose.configurationProvider.applyConfigs(dir, params)
        }
        deproxy = new Deproxy()
        deproxy.addEndpoint(properties.targetPort, 'origin service')
        identity = new MockIdentityV2Service(properties.identityPort, properties.targetPort)
        deproxy.addEndpoint(properties.identityPort, 'identity service', null, identity.handler)
        repose.start()
    }

    def setup() {
        identity.resetHandlers()
        identity.resetCounts()
        identity.client_token = UUID.randomUUID().toString()
        identity.tokenExpiresAt = DateTime.now().plusDays(1)
        identity.client_userid = '456'
    }

    def "delegate non-tenanted access for unrecognized role #role"() {
        when:
        def chain = request('GET', '/servers/test', ['content-type': 'application/json', 'x-roles': role])

        then:
        delegation(chain, 403) == 'User did not have the required endpoint'

        where:
        role << ['user-admin', 'non-admin', null, '', 'openstack%2Cadmin', 'admin%20']
    }

    def "delegate a missing service endpoint for #method"() {
        given:
        reposeLogSearch.cleanLog()

        when:
        def chain = request(method, "/v1/$identity.client_token/ss")

        then:
        delegation(chain, 403) == 'User did not have the required endpoint'
        reposeLogSearch.awaitByString('Delegating with status 403 caused by: User did not have the required endpoint').size() == 1

        where:
        method << ['GET', 'POST', 'PUT', 'PATCH', 'DELETE']
    }

    def "delegate #operation error #errorCode with status #expected"() {
        given:
        if (operation == 'admin') {
            clearAdminToken()
            identity.generateTokenHandler = { request, xml -> new Response(errorCode) }
        } else {
            identity.getEndpointsHandler = { token, request -> new Response(errorCode) }
        }

        when:
        def chain = request('GET', '/')

        then:
        delegation(chain, expected)
        if (operation == 'admin') {
            assert identity.generateTokenCount == 1
            assert identity.getEndpointsCount == 0
        } else {
            assert identity.getEndpointsCount > 0
        }

        where:
        errorCode | adminStatus | endpointStatus
        400       | 500         | 500
        401       | 500         | 500
        402       | 500         | 500
        403       | 500         | 500
        404       | 500         | 401
        413       | 503         | 503
        429       | 503         | 503
        500       | 502         | 502
        501       | 502         | 502
        502       | 502         | 502
        503       | 502         | 502
        combined:
        operation << ['admin', 'endpoints']
        expected = operation == 'admin' ? adminStatus : endpointStatus
    }

    // A cached token would exercise the refresh path, which wraps every acquisition failure as a 500.
    private void clearAdminToken() {
        identity.getEndpointsHandler = { token, request -> new Response(401) }
        identity.generateTokenHandler = { request, xml -> new Response(401) }
        assert delegation(request('GET', '/'), 500)
        identity.resetCounts()
        identity.resetHandlers()
    }

    private MessageChain request(String method, String path, Map headers = [:]) {
        deproxy.makeRequest(url: reposeEndpoint + path, method: method,
            headers: headers + ['X-Auth-Token': identity.client_token])
    }

    private static String delegation(MessageChain chain, int status) {
        assert chain.receivedResponse.code == '200'
        assert chain.handlings.size() == 1
        def headers = chain.handlings.first().request.headers
        assert headers.getCountByName('X-Delegated') == 1
        def match = headers.getFirstValue('X-Delegated') =~ /^status_code=${status}`component=keystone-v2`message=(.+);q=0\.3$/
        assert match.matches()
        match.group(1)
    }
}
