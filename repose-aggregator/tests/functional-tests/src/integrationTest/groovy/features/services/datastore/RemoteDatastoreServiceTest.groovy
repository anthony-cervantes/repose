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
import org.openrepose.framework.test.ReposeConfigurationProvider
import org.openrepose.framework.test.ReposeLogSearch
import org.openrepose.framework.test.ReposeValveLauncher
import org.openrepose.framework.test.TestProperties
import org.rackspace.deproxy.Deproxy
import spock.lang.Specification
import spock.lang.Tag

import java.util.concurrent.TimeUnit

import static jakarta.servlet.http.HttpServletResponse.SC_OK
import static jakarta.servlet.http.HttpServletResponse.SC_REQUEST_ENTITY_TOO_LARGE
import static org.openrepose.framework.test.ReposeLauncher.MAX_STARTUP_TIME
import static org.springframework.http.HttpStatus.I_AM_A_TEAPOT

@Tag("scaffold.category.Intense")
class RemoteDatastoreServiceTest extends Specification {
    private final Deproxy deproxy = new Deproxy()
    private final int datastorePort = PortFinder.instance.nextOpenPort
    private final int targetPort = PortFinder.instance.nextOpenPort
    private final Map<String, Integer> ports = [:]
    private final Map<String, ReposeValveLauncher> nodes = [:]
    private final Map headers = ['X-PP-User': 'user', 'X-PP-Groups': '10_per_hour']

    def setup() {
        deproxy.addEndpoint(targetPort, 'origin service')
    }

    def cleanup() {
        try {
            nodes.values().each { it.stop() }
        } finally {
            deproxy.shutdown()
        }
    }

    private void startNodes(String... names) {
        // Launch the processes together, then wait for every node's filter chain.
        def logs = names.collect { name ->
            def properties = new TestProperties(RemoteDatastoreServiceTest.name.replace('.', '/') + "/$name")
            properties.reposePort = ports.computeIfAbsent(name) { PortFinder.instance.nextOpenPort }
            properties.targetPort = targetPort
            def provider = new ReposeConfigurationProvider(properties)
            def log = new ReposeLogSearch(properties.logFile)
            log.cleanLog()

            def type = name == 'remote' ? 'datastore' : 'client'
            def params = properties.defaultTemplateParams + [datastorePort: datastorePort]
            provider.cleanConfigDirectory()
            provider.applyConfigs('common', params)
            provider.applyConfigs("features/services/datastore/remote/$type", params)

            def node = new ReposeValveLauncher(provider, properties)
            nodes[name] = node
            node.start(false, false, type)
            log
        }
        logs.each { it.awaitByString('Repose ready', 1, MAX_STARTUP_TIME, TimeUnit.SECONDS) }
    }

    private void stopNode(String name) {
        nodes[name].stop()
        nodes.remove(name)
    }

    private void verifyRequests(String name, int count, int status = SC_OK) {
        count.times {
            def chain = deproxy.makeRequest(url: "http://localhost:${ports[name]}", headers: headers)
            assert chain.receivedResponse.code as int == status
            assert chain.handlings.size() == (status == SC_OK ? 1 : 0)
        }
    }

    private void verifySharedLimit() {
        verifyRequests('repose1', 5)
        verifyRequests('repose2', 5)
        verifyRequests('repose1', 1, SC_REQUEST_ENTITY_TOO_LARGE)
        verifyRequests('repose2', 1, SC_REQUEST_ENTITY_TOO_LARGE)
    }

    private void verifyLocalLimits() {
        verifyRequests('repose1', 10)
        verifyRequests('repose2', 10)
    }

    def "both clients count towards the same default rate limit"() {
        given:
        startNodes('remote', 'repose1', 'repose2')
        headers['X-PP-Groups'] = 'group'

        expect:
        verifySharedLimit()
    }

    def "rate limits survive client replacement while the datastore remains running"() {
        given:
        startNodes('repose1', 'remote')
        verifyRequests('repose1', 10)

        when:
        stopNode('repose1')
        startNodes('repose2')

        then:
        verifyRequests('repose2', 1, SC_REQUEST_ENTITY_TOO_LARGE)
    }

    def "clients reconnect after the remote datastore restarts"() {
        given:
        startNodes('repose1', 'repose2', 'remote')
        verifyRequests('repose1', 1)
        verifyRequests('repose2', 1)

        when:
        stopNode('remote')

        then:
        verifyLocalLimits()

        when:
        startNodes('remote')

        then:
        verifySharedLimit()
    }

    def "clients enforce independent fresh limits during a datastore outage"() {
        given:
        startNodes('repose1', 'repose2', 'remote')
        verifyRequests('repose1', 1)
        verifyRequests('repose2', 1)

        when:
        stopNode('remote')

        then:
        verifyLocalLimits()
        verifyRequests('repose1', 1, SC_REQUEST_ENTITY_TOO_LARGE)
        verifyRequests('repose2', 1, SC_REQUEST_ENTITY_TOO_LARGE)
    }

    def "the datastore rejects requests that bypass the rate limiting clients"() {
        given:
        startNodes('remote', 'repose1', 'repose2')

        expect:
        verifyRequests('repose1', 1)
        verifyRequests('repose2', 1)
        verifyRequests('remote', 1, I_AM_A_TEAPOT.value())
    }
}
