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
package features.services.datastore

import org.openrepose.framework.test.PortFinder
import org.openrepose.framework.test.ReposeValveTest
import org.rackspace.deproxy.Deproxy
import spock.lang.Tag

@Tag("scaffold.category.Services")
@Tag("scaffold.category.Intense")
class DistDatastoreServiceBurstTest extends ReposeValveTest {
    def setupSpec() {
        deproxy = new Deproxy()
        deproxy.addEndpoint(properties.targetPort)
        def params = properties.defaultTemplateParams + [datastorePort1: PortFinder.instance.nextOpenPort]
        repose.configurationProvider.applyConfigs('common', params)
        repose.configurationProvider.applyConfigs('features/services/datastore/burst', params)
        repose.start()
        waitUntilReadyToServiceRequests('401')
    }

    def "the distributed store enforces a single ten-request budget across 30 clients"() {
        when:
        def results = runClients(30) {
            (1..20).collect {
                deproxy.makeRequest(url: reposeEndpoint, headers: ['X-PP-User': '1']).receivedResponse.code
            }
        }

        then:
        results.flatten().countBy { it } == ['200': 10, '413': 590]
    }
}
