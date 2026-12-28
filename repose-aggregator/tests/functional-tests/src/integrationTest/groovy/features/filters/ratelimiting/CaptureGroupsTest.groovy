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

import org.openrepose.framework.test.ReposeValveTest
import org.rackspace.deproxy.Deproxy
import spock.lang.Tag

@Tag("scaffold.category.Filters")
class CaptureGroupsTest extends ReposeValveTest {
    def setupSpec() {
        deproxy = new Deproxy()
        deproxy.addEndpoint(properties.targetPort)
        def params = properties.defaultTemplateParams
        repose.configurationProvider.applyConfigs('common', params)
        repose.configurationProvider.applyConfigs('features/filters/ratelimiting/capturegroups', params)
        repose.start()
        repose.waitForNon500FromUrl(reposeEndpoint)
    }

    private void verifyRequests(String user, String path, List<String> expected, String group = 'group') {
        def headers = ['X-PP-User': user, 'X-PP-Groups': group]
        expected.each { status ->
            def call = deproxy.makeRequest(url: "$reposeEndpoint$path", headers: headers)
            assert call.receivedResponse.code == status
            assert call.handlings.size() == (status == '200' ? 1 : 0)
        }
    }

    def "different captured values have independent limits"() {
        expect:
        ['abc', 'def'].each { server ->
            ['123', '456'].each { instance ->
                verifyRequests('user1', "/servers/$server/instances/$instance", ['200', '200', '413'])
            }
        }
    }

    def "the rate limit key preserves capture #property"() {
        expect:
        verifyRequests(user, first, ['200', '200'])
        verifyRequests(user, second, ['200', '200'])
        verifyRequests(user, first, ['413'])
        verifyRequests(user, second, ['413'])

        where:
        property     | user    | first                        | second
        'boundaries' | 'user2' | '/servers/abc/instances/def' | '/servers/abcde/instances/f'
        'order'      | 'user8' | '/servers/abc/instances/def' | '/servers/def/instances/abc'
    }

    def "two users have separate limits for the same resource"() {
        expect:
        ['user3', 'user4'].each { user ->
            verifyRequests(user, '/servers/abc/instances/123', ['200', '200', '413'])
        }
    }

    def "without captures the entire pattern shares one limit"() {
        expect:
        verifyRequests('user5', '/objects/abc/things/123', ['200', '200', '413'], 'no-captures')
        verifyRequests('user5', '/objects/def/things/456', ['413'], 'no-captures')
    }

    def "different limits keep identical captures separate"() {
        expect:
        ['abc', 'def'].each { id ->
            verifyRequests('user7', "/v1/$id/servers", ['200', '200', '413'], 'separate-limits')
            verifyRequests('user7', "/v2/$id/images", ['200', '200', '413'], 'separate-limits')
        }
    }

    // D-16373, RFC 3986 sections 2.1 and 2.3
    def "equivalent paths share a limit across #encoding"() {
        expect:
        verifyRequests(user, first, ['200', '200', '413'])
        verifyRequests(user, equivalent, ['413'])

        where:
        encoding                | user     | first                              | equivalent
        'unreserved characters' | 'user9'  | '/servers/abc/instances/123'       | '/servers/abc/instances/%31%32%33'
        'hex digit case'        | 'user10' | '/servers/%6a%6b%6c/instances/123' | '/servers/%6A%6B%6C/instances/123'
    }
}
