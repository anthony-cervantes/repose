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
package features.core.startup

import groovy.xml.XmlParser
import groovy.xml.XmlUtil
import org.openrepose.framework.test.ReposeValveTest
import org.rackspace.deproxy.Deproxy
import spock.lang.Tag

@Tag("scaffold.category.Core")
class ReposeStartupTest extends ReposeValveTest {
    def "start with the installation configs and route to a local origin"() {
        given:
        deproxy = new Deproxy()
        deproxy.addEndpoint(properties.targetPort)
        def provider = repose.configurationProvider
        def params = properties.defaultTemplateParams
        ['valve', 'extensions-filter-bundle', 'filter-bundle'].each { artifact ->
            provider.applyConfigs("../../../../artifacts/$artifact/src/config/filters", params)
        }
        // Use the test deployment directories and send requests only to Deproxy.
        provider.applyConfigs('common', params)
        def model = new XmlParser().parse(provider.systemModel)
        model.nodes.node[0].@'http-port' = properties.reposePort.toString()
        model.destinations.endpoint[0].@hostname = 'localhost'
        model.destinations.endpoint[0].@port = properties.targetPort.toString()
        provider.systemModel.setText(XmlUtil.serialize(model), 'UTF-8')

        when:
        repose.start()
        def chain = deproxy.makeRequest(url: reposeEndpoint)

        then:
        chain.receivedResponse.code == '200'
        chain.handlings.size() == 1
    }
}
