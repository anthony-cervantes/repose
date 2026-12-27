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
import spock.lang.Unroll

@Tag("scaffold.category.XmlParsing")
class ApiValidatorEnableCoverageFalseTest extends ReposeValveTest {
    def setupSpec() {
        deproxy = new Deproxy()
        deproxy.addEndpoint(properties.targetPort)

        def params = properties.getDefaultTemplateParams()
        repose.configurationProvider.applyConfigs("common", params)
        repose.configurationProvider.applyConfigs("features/filters/apivalidator/common", params)
        repose.configurationProvider.applyConfigs("features/filters/apivalidator/statemachine/common", params)
        repose.configurationProvider.applyConfigs("features/filters/apivalidator/statemachine/enableapicoveragefalse", params)
        repose.start()

        repose.waitForNon500FromUrl(reposeEndpoint)
    }

    def setup() {
        reposeLogSearch.cleanLog()
    }

    @Unroll("API coverage disabled for #roles")
    def "roles still control access without coverage meters or path logs"() {
        given:
        def headers = roles == null ? null : ['x-roles': roles]

        when:
        def chain = deproxy.makeRequest(url: reposeEndpoint + '/a', method: 'GET', headers: headers)
        def beans = repose.jmx.getMBeanNames('com.rackspace.com.papi.components.checker:*')

        then:
        chain.receivedResponse.code == status
        beans.count { it.getKeyProperty('scope')?.startsWith('raxRolesEnabled') && it.getKeyProperty('name') == 'checker' } == 1
        !beans.any { it.getKeyProperty('type')?.contains('Handler') }
        reposeLogSearch.searchByString('api-coverage-logger - ').empty
        new File(repose.configurationProvider.reposeConfigDir, 'output.dot').length() > 0

        where:
        roles                                | status
        'raxRolesEnabled, a:observer'        | '200'
        'raxRolesEnabled, a:observer, a:bar' | '200'
        'raxRolesEnabled, a:bar, a:admin'    | '200'
        'raxRolesEnabled, a:admin'           | '200'
        'raxRolesEnabled'                    | '404'
        'raxRolesEnabled, a:creator'         | '404'
        null                                 | '403'
    }
}
