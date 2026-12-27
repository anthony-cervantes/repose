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
package features.filters.ratelimiting

import org.joda.time.DateTime
import org.openrepose.framework.test.ReposeValveTest
import org.openrepose.framework.test.mocks.MockIdentityV3Service
import org.rackspace.deproxy.Deproxy
import spock.lang.Shared
import spock.lang.Tag

@Tag("scaffold.category.Filters")
class RateLimitingByRolesTest extends ReposeValveTest {
    @Shared MockIdentityV3Service identity

    def setupSpec() {
        identity = new MockIdentityV3Service(properties.identityPort, properties.targetPort)
        deproxy = new Deproxy()
        deproxy.addEndpoint(properties.targetPort, 'origin service')
        deproxy.addEndpoint(properties.identityPort, 'identity service', null, identity.handler)
        def params = properties.defaultTemplateParams
        repose.configurationProvider.applyConfigs('common', params)
        repose.configurationProvider.applyConfigs('features/filters/ratelimiting/ratelimitbyroletest', params)
        repose.start()
        waitUntilReadyToServiceRequests('401')
    }

    private static List<String> values(headers, String name) {
        return headers.findAll(name).collectMany { it.split(',')*.trim() }
    }

    def "apply the one-request limit only to test-admin after translating all roles into groups"() {
        given:
        identity.resetParameters()
        identity.client_token = UUID.randomUUID().toString()
        identity.client_username = UUID.randomUUID().toString()
        identity.tokenExpiresAt = DateTime.now().plusDays(1)
        identity.service_admin_role = role
        def encodings = ['gzip', 'deflate', 'br', 'identity', '*;q=0']
        def headers = [
            'Content-Type': 'application/json',
            'X-Subject-Token': identity.client_token,
            'Accept-Encoding': encodings.join(', ')
        ] + extraHeaders
        def request = [url: "$reposeEndpoint/servers/$identity.client_domainid/", headers: headers]

        when:
        def first = deproxy.makeRequest(request)

        then:
        first.receivedResponse.code == '200'
        first.handlings.size() == 1
        def forwarded = first.handlings.first().request.headers
        def roles = [role, 'member'] + extraHeaders.values()
        values(forwarded, 'X-Roles').sort() == roles.sort()
        def groups = values(forwarded, 'X-PP-Groups').collect { it.replaceFirst(/;q=1(?:\.0+)?$/, '') }
        groups.sort() == (roles + ['Developers', 'Repose Developers', 'Secure Developers']).sort()
        values(forwarded, 'something') == encodings

        when:
        def second = deproxy.makeRequest(request)

        then:
        second.receivedResponse.code == secondStatus
        second.handlings.size() == forwardedCount

        where:
        role                  | extraHeaders                           || secondStatus | forwardedCount
        'test-admin'          | [:]                                    || '413'        | 0
        'service:admin-role1' | [:]                                    || '200'        | 1
        'service:admin-role1' | ['x-roles': 'test', 'X-Roles': 'user'] || '200'        | 1
    }
}
