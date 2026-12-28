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
package features.core.powerfilter

import org.openrepose.framework.test.ReposeValveTest
import org.rackspace.deproxy.Deproxy
import spock.lang.Tag

import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

@Tag("scaffold.category.Core")
class GraphiteTest extends ReposeValveTest {
    def "Graphite reports the three successful responses"() {
        given:
        def graphite = new ServerSocket(0)
        def receiver = Executors.newVirtualThreadPerTaskExecutor()
        String metric = "test.1.metrics.${jmxHostname}.org.openrepose.core.ResponseCode.Repose.2XX.count"
        def reported = receiver.submit({ readMetric(graphite, "$metric 3 ") } as Callable<Boolean>)

        deproxy = new Deproxy()
        deproxy.addEndpoint(properties.targetPort)
        def params = properties.defaultTemplateParams + [graphitePort: graphite.localPort]
        repose.configurationProvider.applyConfigs('common', params)
        repose.configurationProvider.applyConfigs('features/core/powerfilter/graphite', params)
        repose.start()

        when:
        def results = ['/endpoint', '/endpoint', '/cluster'].collect { path ->
            deproxy.makeRequest(url: reposeEndpoint + path).receivedResponse.code
        }

        then:
        results == ['200', '200', '200']
        reported.get(5, TimeUnit.SECONDS)

        cleanup:
        graphite?.close()
        receiver?.shutdownNow()
    }

    private static boolean readMetric(ServerSocket graphite, String prefix) {
        while (!graphite.closed) {
            boolean found = graphite.accept().withCloseable { client ->
                def reader = client.inputStream.newReader('UTF-8')
                String line
                while ((line = reader.readLine()) != null) {
                    if (line.startsWith(prefix)) return true
                }
                false
            }
            if (found) return true
        }
        false
    }
}
