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
package features.core.configloadingandreloading

import org.openrepose.framework.test.PortFinder
import org.openrepose.framework.test.ReposeValveTest
import org.rackspace.deproxy.Deproxy
import spock.lang.Shared

import java.util.regex.Pattern

abstract class ConfigLoadingSpec extends ReposeValveTest {
    @Shared
    private Map params
    boolean expectCleanShutdown = true

    def setupSpec() {
        params = properties.defaultTemplateParams
        params.datastorePort = PortFinder.instance.getNextOpenPort()
        deproxy = new Deproxy()
        deproxy.addEndpoint(properties.targetPort)
    }

    def cleanup() {
        // Each iteration starts a new Valve on the same ports.
        repose.stop(throwExceptionOnKill: expectCleanShutdown)
    }

    protected void prepareConfigs(String component, String state, boolean includeDefaults = true) {
        repose.configurationProvider.cleanConfigDirectory()
        if (includeDefaults) {
            repose.configurationProvider.applyConfigs('common', params)
        }
        if (component != 'container') {
            applyConfig('container', 'good')
        }
        if (component != 'system-model') {
            applyConfig(component, 'common')
        }
        if (state) {
            applyConfig(component, state)
        }
    }

    protected void awaitInvalidConfig(String expectedClass) {
        // The watcher can take a full 15-second poll interval before parsing the update.
        def message = 'Configuration update error. Reason: Parsed object from XML does not match ' +
            "the expected configuration class. Expected: $expectedClass"
        reposeLogSearch.awaitByString(Pattern.quote(message), 1, 35)
    }

    protected void applyConfig(String component, String state) {
        repose.configurationProvider.applyConfigs("features/core/configloadingandreloading/${component}-$state", params)
    }
}
