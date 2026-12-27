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
package features.core.phonehomeservice

import groovy.json.JsonSlurper
import org.openrepose.framework.test.PortFinder
import org.openrepose.framework.test.ReposeLogSearch
import org.openrepose.framework.test.ReposeValveTest
import org.rackspace.deproxy.Deproxy
import org.rackspace.deproxy.Endpoint
import org.rackspace.deproxy.Response
import spock.lang.Shared
import spock.lang.Tag

import java.time.Instant

@Tag("scaffold.category.Core")
class PhoneHomeServiceTest extends ReposeValveTest {
    @Shared
    Endpoint phoneHome
    @Shared
    ReposeLogSearch usageLog

    def setupSpec() {
        deproxy = new Deproxy()
        deproxy.addEndpoint(properties.targetPort, 'origin service')
        phoneHome = deproxy.addEndpoint(properties.phonehomePort, 'phone home service')
        usageLog = new ReposeLogSearch(new File(properties.runDirectory, 'logs/phone-home.log').path)
    }

    def cleanup() {
        repose.stop()
    }

    private void startWith(String scenario) {
        reposeLogSearch.cleanLog()
        usageLog.cleanLog()
        def params = properties.defaultTemplateParams + [datastorePort: PortFinder.instance.getNextOpenPort()]
        repose.configurationProvider.cleanConfigDirectory()
        repose.configurationProvider.applyConfigs('common', params)
        repose.configurationProvider.applyConfigs('features/core/phonehomeservice/common', params)
        repose.configurationProvider.applyConfigs("features/core/phonehomeservice/$scenario", params)
        // The listener registers before Repose applies its logging configuration.
        repose.addToEnvironment('LOG4J_CONFIGURATION_FILE', new File(properties.configDirectory, 'log4j2-test.xml').toURI().toString())
        repose.start()
    }

    def "send an update at startup without configured filters"() {
        given:
        phoneHome.defaultHandler = { new Response(200) }
        startWith('nofilter')

        expect:
        deproxy.makeRequest(url: reposeEndpoint).receivedResponse.code == '200'
        reposeLogSearch.searchByString('PhoneHomeService - Registering system model listener')
        reposeLogSearch.searchByString('PhoneHomeService - Sending usage data update to data collection service')
        reposeLogSearch.searchByString('PhoneHomeService - Could not send an update to the collection service').isEmpty()
    }

    def "record the configured filters and runtime even if the collector rejects the update"() {
        given:
        phoneHome.defaultHandler = { new Response(400) }
        startWith('somefilters')

        when:
        def response = deproxy.makeRequest(url: reposeEndpoint + '/allmethods/test',
            headers: ['X-PP-User': 'test', 'X-PP-Groups': 'allmethods']).receivedResponse
        def line = new JsonSlurper().parseText(usageLog.awaitByString('repose-test-service2').last())

        then:
        response.code == '200'
        reposeLogSearch.searchByString('Update to the collection service failed with status code 400')
        line.serviceId == 'repose-test-service2'
        line.contactEmail == 'repose.core@rackspace.com'
        line.reposeVersion == properties.reposeVersion
        line.filters == ['rate-limiting']
        line.services == ['dist-datastore']
        Instant.parse(line.createdAt).toEpochMilli() == line.createdAtMillis
        line.jreVersion == System.getProperty('java.version')
        line.jvmName == System.getProperty('java.vm.name')
    }
}
