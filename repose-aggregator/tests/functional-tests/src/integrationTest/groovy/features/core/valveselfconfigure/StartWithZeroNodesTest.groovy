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
package features.core.valveselfconfigure

import spock.lang.Tag
import org.openrepose.framework.test.ReposeValveTest
import org.rackspace.deproxy.Deproxy

import java.util.concurrent.TimeUnit

import static org.openrepose.framework.test.ReposeLauncher.MAX_STARTUP_TIME

@Tag("scaffold.category.Core")
class StartWithZeroNodesTest extends ReposeValveTest {

    def setupSpec() {
        deproxy = new Deproxy()
        deproxy.addEndpoint(properties.targetPort)

        def params = properties.defaultTemplateParams
        repose.configurationProvider.applyConfigs('common', params)
        repose.configurationProvider.applyConfigs('features/core/valveselfconfigure/container-no-port', params)
        repose.configurationProvider.applyConfigs('features/core/valveselfconfigure/zero-nodes', params)
        reposeLogSearch.cleanLog()
        repose.start(waitOnJmxAfterStarting: false)
        reposeLogSearch.awaitByString(
            'Configuration update error. Reason: Parsed object from XML does not match the expected ' +
                'configuration class. Expected: org.openrepose.core.systemmodel.config.SystemModel',
            1, MAX_STARTUP_TIME, TimeUnit.SECONDS)
    }

    def "a running Valve starts serving after a valid node replaces the empty system model"() {
        when:
        deproxy.makeRequest(url: reposeEndpoint)

        then:
        thrown(ConnectException)

        when:
        def params = properties.defaultTemplateParams + [host: 'localhost', port: properties.reposePort]
        repose.configurationProvider.applyConfigs('features/core/valveselfconfigure/one-node', params)
        reposeLogSearch.awaitByString('node-1 -- Repose ready', 1, MAX_STARTUP_TIME, TimeUnit.SECONDS)
        def chain = deproxy.makeRequest(url: reposeEndpoint)

        then:
        chain.receivedResponse.code == '200'
        chain.handlings.size() == 1
    }
}
