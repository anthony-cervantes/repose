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
package features.filters.headertranslation

import com.sun.net.httpserver.HttpServer
import org.apache.http.client.ResponseHandler
import org.apache.http.client.config.RequestConfig
import org.apache.http.client.methods.HttpGet
import org.apache.http.impl.client.HttpClients
import org.openrepose.framework.test.ReposeValveTest
import spock.lang.Tag

import java.util.concurrent.Executors

import static org.openrepose.framework.test.ReposeLauncher.MAX_STARTUP_TIME

@Tag("scaffold.category.Filters")
class ReliabilityTest extends ReposeValveTest {
    def setupSpec() {
        def params = properties.defaultTemplateParams
        reposeLogSearch.cleanLog()
        repose.configurationProvider.applyConfigs('common', params)
        repose.configurationProvider.applyConfigs('features/filters/headertranslation/common', params)
        repose.start()
        assert reposeLogSearch.awaitByString(' -- Repose ready', 1, MAX_STARTUP_TIME)
    }

    def "each translated header retains its value under concurrent load"() {
        given:
        int clients = 200
        int calls = 100
        // Serve all clients without recording a Deproxy message chain per request.
        def origin = HttpServer.create(new InetSocketAddress('localhost', properties.targetPort), clients)
        origin.executor = Executors.newVirtualThreadPerTaskExecutor()
        origin.createContext('/') { exchange ->
            def headers = exchange.requestHeaders
            def original = headers.getFirst('X-OneToMany-A')
            def matches = original && ['X-OneToMany-C', 'X-OneToMany-D'].every { headers.getFirst(it) == original }
            exchange.sendResponseHeaders(matches ? 200 : 500, -1)
            exchange.close()
        }
        origin.start()

        def config = RequestConfig.custom().setConnectTimeout(30000).setSocketTimeout(30000)
                .setConnectionRequestTimeout(30000).build()
        def client = HttpClients.custom().setMaxConnTotal(clients).setMaxConnPerRoute(clients)
                .setDefaultRequestConfig(config).build()
        def status = { response -> response.statusLine.statusCode } as ResponseHandler<Integer>

        when:
        def results = client.withCloseable { http ->
            runClients(clients) { worker ->
                (1..calls).collect { call ->
                    def get = new HttpGet(reposeEndpoint)
                    get.addHeader('X-OneToMany-A', "client-$worker-call-$call")
                    http.execute(get, status)
                }
            }
        }

        then:
        results.flatten().countBy { it } == [(200): clients * calls]

        cleanup:
        origin?.stop(0)
        origin?.executor?.close()
    }
}
