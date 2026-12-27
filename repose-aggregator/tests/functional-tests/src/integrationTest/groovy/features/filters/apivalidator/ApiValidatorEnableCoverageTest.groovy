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

import groovy.json.JsonOutput
import org.openrepose.framework.test.ReposeValveTest
import org.rackspace.deproxy.Deproxy
import spock.lang.Tag
import spock.lang.Unroll

@Tag("scaffold.category.XmlParsing")
class ApiValidatorEnableCoverageTest extends ReposeValveTest {
    private static final String HANDLERS = 'com.rackspace.com.papi.components.checker:type=handler.InstrumentedHandler,scope=raxRolesEnabled*,*'
    private static final Set<String> METERS = ['S0', 'SA', 'S0_a_admin'] as Set

    // The paths are defined by statemachine.checker. A failed method can visit multiple branches.
    private static final List OBSERVER_GET = ['S0', 'S0_a_observer', 'd58e4_a_observer', 'd58e5_a_observer', 'SA']
    private static final List ADMIN_GET = ['S0', 'S0_a_admin', 'd58e4_a_admin', 'd58e5_a_admin', 'SA']
    private static final List ADMIN_POST = ['S0', 'S0_a_admin', 'd58e4_a_admin', 'd58e9_a_admin', 'SA']
    private static final List ADMIN_DELETE = ['S0', 'S0_a_admin', 'd58e4_a_admin', 'd58e12_a_admin', 'SA']
    private static final List OBSERVER_DENIED = ['S0', 'S0_a_observer', 'd58e4_a_observer', 'd58e4MF_a_observer']
    private static final List ADMIN_DENIED = ['S0', 'S0_a_admin', 'd58e4_a_admin', 'd58e4MF_a_admin']
    private static final List MASKED = ['S0', 'S0UF_']

    def setupSpec() {
        deproxy = new Deproxy()
        deproxy.addEndpoint(properties.targetPort)

        def params = properties.getDefaultTemplateParams()
        repose.configurationProvider.applyConfigs("common", params)
        repose.configurationProvider.applyConfigs("features/filters/apivalidator/common", params)
        repose.configurationProvider.applyConfigs("features/filters/apivalidator/statemachine", params)
        repose.configurationProvider.applyConfigs("features/filters/apivalidator/statemachine/common", params)
        repose.start()

        repose.waitForNon500FromUrl(reposeEndpoint)
    }

    def setup() {
        reposeLogSearch.cleanLog()
    }

    private Map counts() {
        def meters = repose.jmx.getMBeanNames(HANDLERS).findAll { it.getKeyProperty('name') in METERS }
        assert meters.size() == METERS.size()
        assert meters.collect { it.getKeyProperty('scope') }.toSet().size() == 1
        def values = meters.collectEntries {
            [(it.getKeyProperty('name')): repose.jmx.getMBeanAttribute(it.toString(), 'Count')]
        }
        assert values.keySet() == METERS
        values
    }

    @Unroll("API coverage records #method for #roles")
    def "each request reports its path and updates only the visited meters"() {
        given:
        def before = counts()
        def headers = roles == null ? null : ['x-roles': roles]

        when:
        def chain = deproxy.makeRequest(url: reposeEndpoint + '/a', method: method, headers: headers)
        def after = counts()
        def paths = reposeLogSearch.searchByString('api-coverage-logger - ').collect {
            it.substring(it.indexOf('{'))
        }

        then:
        chain.receivedResponse.code == status
        paths == (steps ? [JsonOutput.toJson([steps: steps])] : [])
        after.S0 == before.S0 + (steps ? 1 : 0)
        after.SA == before.SA + (status == '200' ? 1 : 0)
        after.S0_a_admin == before.S0_a_admin + adminVisits
        new File(repose.configurationProvider.reposeConfigDir, 'output.dot').length() > 0

        where:
        method   | roles                                  | status | steps           | adminVisits
        'GET'    | 'raxRolesEnabled, a:observer'          | '200'  | OBSERVER_GET    | 0
        'GET'    | 'raxRolesEnabled, a:observer, a:bar'   | '200'  | OBSERVER_GET    | 0
        'GET'    | 'raxRolesEnabled, a:bar, a:admin'      | '200'  | ADMIN_GET       | 1
        'GET'    | 'raxRolesEnabled, a:admin'             | '200'  | ADMIN_GET       | 1
        'GET'    | 'raxRolesEnabled'                      | '404'  | MASKED          | 0
        'GET'    | 'raxRolesEnabled, a:creator'           | '404'  | MASKED          | 0
        'GET'    | null                                   | '403'  | []              | 0
        'POST'   | 'raxRolesEnabled, a:admin'             | '200'  | ADMIN_POST      | 1
        'POST'   | 'raxRolesEnabled, a:bar, a:admin'      | '200'  | ADMIN_POST      | 1
        'POST'   | 'raxRolesEnabled'                      | '404'  | MASKED          | 0
        'POST'   | 'raxRolesEnabled, a:observer'          | '405'  | OBSERVER_DENIED | 0
        'POST'   | 'raxRolesEnabled, a:bar'               | '404'  | MASKED          | 0
        'POST'   | 'raxRolesEnabled, a:bar, a:observer'   | '405'  | OBSERVER_DENIED | 0
        'POST'   | 'raxRolesEnabled, a:creator'           | '404'  | MASKED          | 0
        'POST'   | null                                   | '403'  | []              | 0
        'DELETE' | 'raxRolesEnabled, a:admin'             | '200'  | ADMIN_DELETE    | 1
        'DELETE' | 'raxRolesEnabled, a:admin, a:bar'      | '200'  | ADMIN_DELETE    | 1
        'DELETE' | 'raxRolesEnabled, a:bar, a:admin'      | '200'  | ADMIN_DELETE    | 1
        'DELETE' | 'raxRolesEnabled, a:observer, a:admin' | '200'  | ADMIN_DELETE    | 1
        'DELETE' | 'raxRolesEnabled, a:bar'               | '404'  | MASKED          | 0
        'DELETE' | 'raxRolesEnabled, a:bar, a:jawsome'    | '404'  | MASKED          | 0
        'DELETE' | 'raxRolesEnabled, observer, creator'   | '404'  | MASKED          | 0
        'DELETE' | null                                   | '403'  | []              | 0
        'PUT'    | 'raxRolesEnabled'                      | '404'  | MASKED          | 0
        'PUT'    | 'raxRolesEnabled, a:bar'               | '404'  | MASKED          | 0
        'PUT'    | 'raxRolesEnabled, a:observer, a:bar'   | '405'  | OBSERVER_DENIED | 0
        'PUT'    | 'raxRolesEnabled, a:bar, a:jawsome'    | '404'  | MASKED          | 0
        'PUT'    | 'raxRolesEnabled, a:admin'             | '405'  | ADMIN_DENIED    | 2
    }
}
