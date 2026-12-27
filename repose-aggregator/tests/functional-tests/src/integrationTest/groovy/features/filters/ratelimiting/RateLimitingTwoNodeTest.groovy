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

import java.util.concurrent.Callable
import java.util.concurrent.Executors

@Tag("scaffold.category.Filters")
class RateLimitingTwoNodeTest extends TwoNodeRateLimitingSpec {
    def setupSpec() {
        startCluster(false)
    }

    def "a burst across two nodes admits at most twice the limit minus one"() {
        given:
        def headers = ['X-PP-User': "burst-$numClients".toString(), 'X-PP-Groups': 'customer']
        int limit = 5

        when:
        // Keep counts local to each client and propagate request failures to the test thread.
        def successes = Executors.newFixedThreadPool(numClients).withCloseable { pool ->
            def clients = (0..<numClients).collect { client ->
                pool.submit({
                    int accepted = 0
                    callsPerClient.times { call ->
                        def endpoint = (client + call) % 2 == 0 ? reposeEndpoint : secondEndpoint
                        def status = deproxy.makeRequest(url: endpoint, headers: headers).receivedResponse.code
                        assert status in ['200', '413']
                        if (status == '200') accepted++
                        Thread.sleep(1000)
                    }
                    accepted
                } as Callable<Integer>)
            }
            clients.sum { it.get() }
        }

        then:
        successes > 0
        successes <= 2 * limit - 1

        where:
        numClients | callsPerClient
        10         | 50
        50         | 10
    }
}
