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
package features.services.datastore

import org.openrepose.framework.test.PortFinder
import org.openrepose.framework.test.ReposeValveTest
import org.rackspace.deproxy.Deproxy
import spock.lang.Tag

@Tag("scaffold.category.Services")
class DistDataStoreMisConfigTest extends ReposeValveTest {
    private void startWithInvalidConfig(String variant, int port = PortFinder.instance.nextOpenPort) {
        def params = properties.defaultTemplateParams + [datastorePort: port]
        reposeLogSearch.cleanLog()
        repose.configurationProvider.applyConfigs('common', params)
        repose.configurationProvider.applyConfigs('features/services/datastore', params)
        repose.configurationProvider.applyConfigs("features/services/datastore/$variant", params)
        repose.start(waitOnJmxAfterStarting: false)
        waitUntilReadyToServiceRequests('503')
    }

    def cleanup() {
        repose.stop(throwExceptionOnKill: false)
    }

    def "report the missing port configuration in #variant"() {
        when:
        startWithInvalidConfig(variant)

        then:
        reposeLogSearch.awaitByString('Configuration update error', 1, 10)
        reposeLogSearch.awaitByString(reason, 1, 10)
        reposeLogSearch.searchByString('NullPointerException').empty

        where:
        variant           | reason
        'noportconfig'    | 'port-config'
        'noportelement'   | "The content of element 'port-config' is not complete"
        'noportattribute' | "Attribute 'port' must appear on element 'port'"
    }

    def "reject a port configured only for a different node"() {
        when:
        startWithInvalidConfig('nodemismatch')

        then:
        reposeLogSearch.awaitByString('Unable to determine Distributed Datastore port for', 1, 10)
        reposeLogSearch.searchByString('NullPointerException').empty
    }

    def "reject datastore port #port outside the valid range"() {
        when:
        startWithInvalidConfig('portranges', port)

        then:
        reposeLogSearch.awaitByString("Distributed Datastore port out of range: $port", 1, 10)
        reposeLogSearch.searchByString('NullPointerException').empty

        where:
        port << [-3, 0, 65536]
    }

    def "remain unavailable after a failed bind and recover on the next configuration"() {
        given:
        // Low-numbered ports can be unprivileged in containers. Hold the port for the entire startup.
        def occupied = new ServerSocket(0)
        int port = occupied.localPort
        deproxy = new Deproxy()
        deproxy.addEndpoint(properties.targetPort)

        when:
        startWithInvalidConfig('portranges', port)

        then:
        reposeLogSearch.awaitByString("Unable to start Distributed Datastore Server instance on $port", 1, 10)
        reposeLogSearch.searchByString('NullPointerException').empty

        when:
        occupied.close()
        def params = properties.defaultTemplateParams + [datastorePort1: port, datastorePort2: PortFinder.instance.nextOpenPort]
        repose.configurationProvider.applyConfigs('features/services/datastore', params)
        waitUntilReadyToServiceRequests('200')

        then:
        deproxy.makeRequest(url: "http://localhost:$port", path: '/powerapi/dist-datastore/objects/missing').receivedResponse.code == '404'

        cleanup:
        occupied?.close()
    }
}
