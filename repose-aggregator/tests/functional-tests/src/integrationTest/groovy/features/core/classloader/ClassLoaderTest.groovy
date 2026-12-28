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
package features.core.classloader

import org.openrepose.framework.test.PortFinder
import org.openrepose.framework.test.ReposeValveTest
import org.rackspace.deproxy.Deproxy
import spock.lang.Tag

@Tag("scaffold.category.Core")
class ClassLoaderTest extends ReposeValveTest {
    def setupSpec() {
        deproxy = new Deproxy()
        deproxy.addEndpoint(properties.targetPort, 'origin service')
    }

    private void startWithBundles(String scenario) {
        properties.reposePort = PortFinder.instance.nextOpenPort
        def params = properties.defaultTemplateParams
        reposeLogSearch.cleanLog()
        repose.configurationProvider.cleanConfigDirectory()
        repose.configurationProvider.applyConfigs('common', params)
        repose.configurationProvider.applyConfigs("features/core/classloader/$scenario", params)
        repose.start()
    }

    def cleanup() {
        repose.stop()
    }

    def "a filter can use a dependency private to its own EAR"() {
        given:
        startWithBundles('one')

        when:
        def valid = deproxy.makeRequest(url: reposeEndpoint, headers: [FOO: 'stuff'])

        then:
        valid.handlings.size() == 1
        valid.receivedResponse.code == '200'

        when:
        def missing = deproxy.makeRequest(url: reposeEndpoint, headers: [BAR: 'stuff'])

        then:
        missing.handlings.empty
        missing.receivedResponse.code == '500'
    }

    def "a separate filter catches the missing dependency from another EAR"() {
        given:
        startWithBundles('two')

        when:
        def chain = deproxy.makeRequest(url: reposeEndpoint, headers: [FOO: 'stuff'])

        then:
        chain.handlings.size() == 1
        chain.receivedResponse.code == '200'
    }

    def "each EAR loads its own version of a shared library"() {
        given:
        startWithBundles('three')

        when:
        def chain = deproxy.makeRequest(url: reposeEndpoint, headers: [FOO: 'stuff'])

        then:
        chain.handlings.size() == 1
        chain.receivedResponse.code == '200'
        reposeLogSearch.searchByString('BAR').size() == 2
        reposeLogSearch.searchByString('BARRR').size() == 1
    }
}
