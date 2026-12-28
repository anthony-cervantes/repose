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
package features.services.opentracing

import org.openrepose.framework.test.ReposeValveTest
import org.openrepose.framework.test.mocks.MockIdentityV2Service
import org.openrepose.framework.test.mocks.MockTracerAgent
import org.openrepose.framework.test.mocks.MockTracerCollector
import org.rackspace.deproxy.Deproxy
import org.rackspace.deproxy.MessageChain
import spock.lang.AutoCleanup
import spock.lang.Shared

import java.nio.charset.StandardCharsets

abstract class OpenTracingSpec extends ReposeValveTest {
    protected static final String HEADER = 'uber-trace-id'
    protected static final List<String> METHODS = ['GET', 'PUT', 'POST', 'PATCH', 'DELETE', 'TRACE', 'HEAD']
    private static final String PARENT = '5f074a7cedaff647:6cfe3defc2e78be5:5f074a7cedaff647:1'
    protected static final List<String> VALID = [PARENT, PARENT.replace(':', '%3A')]
    protected static final List<String> INVALID = ['fake', null]

    @Shared @AutoCleanup MockTracerAgent agent
    @Shared @AutoCleanup('shutdown') Deproxy collectorServer
    @Shared MockTracerCollector collector
    @Shared MockIdentityV2Service identity

    protected void startTracing(String scenario = null, String transport = null) {
        def params = properties.defaultTemplateParams
        def config = repose.configurationProvider
        def base = 'features/services/opentracing'
        config.applyConfigs('common', params)
        config.applyConfigs("$base/common", params)

        deproxy = new Deproxy()
        deproxy.addEndpoint(properties.targetPort, 'origin service')
        if (scenario == 'withkeystone') {
            config.applyConfigs("$base/withkeystone", params)
            identity = new MockIdentityV2Service(properties.identityPort, properties.targetPort)
            deproxy.addEndpoint(properties.identityPort, 'identity service', null, identity.handler)
        }

        if (transport == 'http') {
            config.applyConfigs("$base/$scenario/http", params + [collectorTracingPort: properties.collectorTracingPort])
            collector = new MockTracerCollector()
            // Asynchronous batches can arrive during the next request. Keep them out of its call history.
            collectorServer = new Deproxy()
            collectorServer.addEndpoint(properties.collectorTracingPort, 'tracer http service', null, collector.handler)
        } else if (transport == 'udp') {
            config.applyConfigs("$base/$scenario/udp", params + [agentTracingPort: properties.agentTracingPort])
            agent = new MockTracerAgent(properties.agentTracingPort)
        } else if (scenario) {
            config.applyConfigs("$base/$scenario", params)
        }

        repose.start(waitOnJmxAfterStarting: false)
        repose.waitForNon500FromUrl(reposeEndpoint)
    }

    protected MessageChain send(String method, Map headers = [:]) {
        String url = reposeEndpoint
        if (identity) {
            identity.with {
                client_token = UUID.randomUUID().toString()
                client_tenantid = 'mytenant'
                client_tenantname = 'mytenantname'
                client_userid = '12345'
            }
            headers += ['content-type': 'application/json', 'X-Auth-Token': identity.client_token]
            url += '/servers/test'
        }
        def chain = deproxy.makeRequest(url: url, method: method, headers: headers)
        assert chain.receivedResponse.code == '200'
        assert chain.handlings.size() == 1
        assert chain.handlings.first().request.method == method
        chain
    }

    protected static String getSpan(def request) {
        assert request.headers.getCountByName(HEADER) == 1
        def value = request.headers.getFirstValue(HEADER)
        assert value
        value
    }

    protected static String decodeSpan(String span) {
        URLDecoder.decode(span, StandardCharsets.UTF_8)
    }

    protected static String spanLog(String span) {
        "Span reported: ${decodeSpan(span)}"
    }
}
