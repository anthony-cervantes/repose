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

import spock.lang.Tag

@Tag("scaffold.category.Filters")
class GlobalRateLimiting2NodesTest extends TwoNodeRateLimitingSpec {
    def setupSpec() {
        startCluster(true)
    }

    def "users on different nodes share the global limit for the same resource"() {
        given:
        def first = ['X-PP-User': 'user1', 'X-PP-Groups': 'customer']
        def second = ['X-PP-User': 'user2', 'X-PP-Groups': 'customer']
        2.times { assertAccepted(reposeEndpoint, first) }
        3.times { assertAccepted(secondEndpoint, second) }

        expect:
        deproxy.makeRequest(url: secondEndpoint + '/service/test', headers: first).receivedResponse.code == '503'
        deproxy.makeRequest(url: reposeEndpoint + '/service/test', headers: second).receivedResponse.code == '503'
    }

    private void assertAccepted(String endpoint, Map headers) {
        def chain = deproxy.makeRequest(url: endpoint + '/service/test', headers: headers)
        assert chain.receivedResponse.code == '200'
        assert chain.handlings.size() == 1
    }
}
