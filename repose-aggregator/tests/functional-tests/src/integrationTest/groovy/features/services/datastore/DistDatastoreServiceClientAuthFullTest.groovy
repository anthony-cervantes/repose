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
import spock.lang.Shared
import spock.lang.Tag

import java.util.concurrent.TimeUnit

import static org.openrepose.framework.test.ReposeLauncher.MAX_STARTUP_TIME

@Tag("scaffold.category.Intense")
class DistDatastoreServiceClientAuthFullTest extends ReposeValveTest {
    @Shared String secondEndpoint

    def setupSpec() {
        def secondPort = PortFinder.instance.nextOpenPort
        secondEndpoint = "http://localhost:$secondPort"
        def params = properties.defaultTemplateParams + [
            reposePort1: properties.reposePort,
            reposePort2: secondPort,
            'repose.node.id': 'node1',
            datastorePort1: PortFinder.instance.nextOpenPort,
            datastorePort2: PortFinder.instance.nextOpenPort
        ]
        def configs = repose.configurationProvider
        configs.applyConfigs('common', params)
        configs.applyConfigs('features/services/datastore/multinode', params)
        configs.applyConfigs('features/services/datastore/multinode/clientauth', params)

        deproxy = new Deproxy()
        deproxy.addEndpoint(properties.targetPort)
        reposeLogSearch.cleanLog()
        repose.start(nodeId: 'node1')
        ['node1', 'node2'].each { node ->
            reposeLogSearch.awaitByString("$node -- Repose ready", 1, MAX_STARTUP_TIME, TimeUnit.SECONDS)
        }
    }

    def "two nodes in one container share the same rate limit"() {
        given:
        def headers = ['X-PP-USER': UUID.randomUUID().toString()]

        when:
        def first = (1..3).collect { deproxy.makeRequest(url: "$reposeEndpoint/test", headers: headers) }
        def blocked = deproxy.makeRequest(url: "$secondEndpoint/test", headers: headers)

        then:
        first*.receivedResponse*.code == ['200', '200', '200']
        first.every { it.handlings.size() == 1 }
        blocked.receivedResponse.code == '413'
        blocked.handlings.empty
    }
}
