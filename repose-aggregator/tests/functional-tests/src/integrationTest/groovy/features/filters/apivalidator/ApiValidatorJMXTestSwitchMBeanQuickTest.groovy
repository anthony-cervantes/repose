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

import javax.management.ObjectName
import java.util.concurrent.TimeUnit

@Tag("scaffold.category.XmlParsing")
class ApiValidatorJMXTestSwitchMBeanQuickTest extends ReposeValveTest {
    private static final String DOMAIN = 'com.rackspace.com.papi.components.checker:*'
    private static final String VALIDATOR = 'com.rackspace.com.papi.components.checker.Validator'
    private static final String CONFIG_DOMAIN = '*:001="org",002="openrepose",003="core",004="services",005="jmx",006="ConfigurationInformation"'
    private static final String CONFIG_CLASS = 'org.openrepose.core.services.jmx.ConfigurationInformation'
    private static final List<String> INITIAL = ['role-1', 'role-2', 'role-3']

    def setupSpec() {
        deproxy = new Deproxy()
        deproxy.addEndpoint(properties.targetPort)
        def params = properties.defaultTemplateParams
        repose.configurationProvider.applyConfigs('common', params)
        repose.configurationProvider.applyConfigs('features/filters/apivalidator/common', params)
        repose.configurationProvider.applyConfigs('features/filters/apivalidator/jmx', params)
        repose.start()
        deproxy.makeRequest(url: reposeEndpoint + '/')
    }

    private List<ObjectName> validators(int count) {
        repose.jmx.getMBeans(DOMAIN, VALIDATOR, count)*.objectName
    }

    private static boolean coversRoles(List<ObjectName> names, List<String> roles) {
        names.size() == roles.size() && roles.every { role ->
            names.count { it.getKeyProperty('scope')?.startsWith(role) } == 1
        }
    }

    private void reload(String directory) {
        reposeLogSearch.cleanLog()
        repose.configurationProvider.applyConfigs("features/filters/apivalidator/$directory", properties.defaultTemplateParams)
        reposeLogSearch.awaitByString('Configuration Updated: org.openrepose.filters.apivalidator.config.ValidatorConfiguration',
            1, 25, TimeUnit.SECONDS)
        deproxy.makeRequest(url: reposeEndpoint + '/')
    }

    def "startup registers the configuration MXBean once"() {
        expect:
        repose.jmx.getMBeans(CONFIG_DOMAIN, CONFIG_CLASS, 1).size() == 1
    }

    def "startup registers one MXBean per validator"() {
        expect:
        coversRoles(validators(3), INITIAL)
    }

    def "a configuration reload replaces every validator MXBean"() {
        given:
        def original = validators(3)
        assert coversRoles(original, INITIAL)

        when:
        reload('jmxupdate')
        def updated = validators(2)

        then:
        coversRoles(updated, ['role-a', 'role-b'])
        Collections.disjoint(original, updated)

        cleanup:
        reload('jmx')
        assert coversRoles(validators(3), INITIAL)
    }
}
