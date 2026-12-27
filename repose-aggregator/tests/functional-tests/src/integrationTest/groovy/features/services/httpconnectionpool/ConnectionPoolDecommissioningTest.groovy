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
package features.services.httpconnectionpool

import org.openrepose.framework.test.ReposeValveTest
import org.rackspace.deproxy.Deproxy
import org.rackspace.deproxy.Response
import spock.lang.Tag

import java.util.concurrent.Callable
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors

import static java.util.concurrent.TimeUnit.SECONDS

@Tag("scaffold.category.Services")
class ConnectionPoolDecommissioningTest extends ReposeValveTest {
    private static final String CONFIGS = 'features/services/httpconnectionpool'

    def setupSpec() {
        deproxy = new Deproxy()
        deproxy.addEndpoint(properties.targetPort)
        captureStartupLogs()
    }

    def cleanup() {
        repose.stop()
    }

    private void configure(String topology, String id, int capacity = 50) {
        repose.configurationProvider.applyConfigs("$CONFIGS/decommissioned/$topology", [poolId: id, capacity: capacity])
    }

    private String startWithPool(String topology = 'onepool', String id = 'default-1') {
        reposeLogSearch.cleanLog()
        def params = properties.defaultTemplateParams
        repose.configurationProvider.applyConfigs('common', params)
        repose.configurationProvider.applyConfigs("$CONFIGS/common", params)
        configure(topology, id)
        repose.start()
        waitUntilReadyToServiceRequests()
        def creation = reposeLogSearch.awaitByString("HTTP client $id has been created with instance ID ")
        assert creation.size() == 1
        creation.first().tokenize().last()
    }

    def "the service creates one HTTP client at startup"() {
        expect:
        UUID.fromString(startWithPool())
    }

    def "reconfiguring an idle pool decommissions the original client"() {
        given:
        def original = startWithPool()

        when:
        configure('onepool', 'replacement', 10)

        then:
        reposeLogSearch.awaitByString("Successfully decommissioned HTTP client $original", 1, 30).size() == 1
    }

    def "decommissioning waits for an active request to finish"() {
        given:
        def original = startWithPool()
        def entered = new CountDownLatch(1)
        def release = new CountDownLatch(1)
        def client = Executors.newSingleThreadExecutor()

        when:
        def request = client.submit({
            deproxy.makeRequest(url: reposeEndpoint, defaultHandler: {
                entered.countDown()
                new Response(release.await(25, SECONDS) ? 200 : 504)
            })
        } as Callable)
        assert entered.await(10, SECONDS)
        configure('onepool', 'replacement', 10)

        then:
        reposeLogSearch.awaitByString("Failed to decommission HTTP client $original as it is still in use", 1, 20)

        when:
        release.countDown()

        then:
        request.get(10, SECONDS).receivedResponse.code == '200'
        reposeLogSearch.awaitByString("Successfully decommissioned HTTP client $original", 1, 30).size() == 1

        cleanup:
        release.countDown()
        client.shutdownNow()
    }

    def "all requests survive two pool changes under load with #topology"() {
        given:
        startWithPool(topology, original)
        def entered = new CountDownLatch(1)
        def clients = Executors.newFixedThreadPool(50)

        when:
        def requests = (1..50).collect {
            clients.submit({
                (1..5).collect { sequence ->
                    deproxy.makeRequest(url: reposeEndpoint, defaultHandler: {
                        entered.countDown()
                        sleep(150 + 100 * sequence)
                        new Response(200)
                    }).receivedResponse.code
                }
            } as Callable)
        }
        assert entered.await(10, SECONDS)
        configure(topology, 'replacement', 10)
        reposeLogSearch.awaitByString('HTTP client replacement has been created', 1, 30)
        configure(topology, original)
        reposeLogSearch.awaitByString("HTTP client $original has been created", 2, 30)

        then:
        requests.collectMany { it.get(120, SECONDS) }.countBy { it } == ['200': 250]

        cleanup:
        clients.shutdownNow()

        where:
        topology  | original
        'onepool' | 'default-1'
        'twopool' | 'pool2'
    }
}
