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
package features.filters.apivalidator

import org.openrepose.framework.test.ReposeValveTest
import org.rackspace.deproxy.Deproxy

import java.util.regex.Pattern

abstract class WadlPathSpec extends ReposeValveTest {
    def setupSpec() {
        deproxy = new Deproxy()
        deproxy.addEndpoint(properties.targetPort)
    }

    def setup() {
        cleanLogDirectory()
        repose.configurationProvider.cleanConfigDirectory()
        repose.configurationProvider.applyConfigs('common', properties.defaultTemplateParams)
        applyValidatorConfigs('common')
    }

    def cleanup() {
        repose.stop()
    }

    protected void applyValidatorConfigs(String directory) {
        repose.configurationProvider.applyConfigs("features/filters/apivalidator/$directory", properties.defaultTemplateParams)
    }

    protected String requestStatus(String role) {
        deproxy.makeRequest(url: "$reposeEndpoint/test", headers: ['X-Roles': role]).receivedResponse.code
    }

    protected void checkWadl(File wadl, String status) {
        repose.start(waitOnJmxAfterStarting: false)
        repose.waitForNon500FromUrl(reposeEndpoint)

        // A missing file fails the initial read. Only the role-bearing request tries to parse it.
        int missing = status == '502' ? 1 : 0
        def uri = wadl.toURI()
        def startupErrors = reposeLogSearch.searchByString(/Could not open configuration .*\.wadl\. Reason:/)
        assert startupErrors.size() == missing
        assert startupErrors.every { it.contains("Could not open configuration ${uri}. Reason:") }
        assert reposeLogSearch.searchByString(Pattern.quote("WADL file changed: $uri")).size() == 1 - missing
        assert reposeLogSearch.searchByString('WADL Processing Error:').empty

        assert requestStatus('test_user') == status
        assert reposeLogSearch.searchByString('WADL Processing Error:').size() == missing
        assert reposeLogSearch.searchByString(Pattern.quote("Validator not available for request: $uri")).size() == missing
    }
}
