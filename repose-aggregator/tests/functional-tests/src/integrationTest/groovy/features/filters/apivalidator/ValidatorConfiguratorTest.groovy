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
import spock.lang.Tag

@Tag("scaffold.category.XmlParsing")
class ValidatorConfiguratorTest extends ReposeValveTest {
    def setupSpec() {
        deproxy = new Deproxy()
        deproxy.addEndpoint(properties.targetPort)
    }

    def setup() {
        cleanLogDirectory()
        applyConfigs('common')
        applyConfigs('features/filters/apivalidator/common')
    }

    def cleanup() {
        repose.stop()
    }

    private void applyConfigs(String directory) {
        repose.configurationProvider.applyConfigs(directory, properties.defaultTemplateParams)
    }

    def "a #path local WADL path returns #status"() {
        given:
        applyConfigs("features/filters/apivalidator/wadlpath/$path")
        repose.start(waitOnJmxAfterStarting: false)
        repose.waitForNon500FromUrl(reposeEndpoint)

        when:
        def chain = deproxy.makeRequest(url: "$reposeEndpoint/test", headers: ['X-Roles': 'test_user'])

        then:
        chain.receivedResponse.code == status
        reposeLogSearch.searchByString('WADL Processing Error:').size() == errors

        where:
        path   | status | errors
        'good' | '404'  | 0
        'bad'  | '502'  | 2
    }

    def "invalid validators return 503 when #reason"() {
        given:
        applyConfigs("features/filters/apivalidator/badconfig/$directory")
        repose.start()

        when:
        def chain = deproxy.makeRequest(url: "$reposeEndpoint/test", headers: ['X-Roles': 'default'])

        then:
        chain.receivedResponse.code == '503'
        !reposeLogSearch.searchByString("Assertion failed for schema type 'ValidatorConfiguration'. $reason").empty

        where:
        directory               | reason
        'dotoutputnotunique'     | 'Dot output files must be unique'
        'validatornamenotunique' | 'Validator names must be unique.'
        'morethanonetruedefined' | 'Only one default validator may be defined.'
    }
}
