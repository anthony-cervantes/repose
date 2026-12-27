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
package features.filters.ratelimiting

import org.openrepose.framework.test.PortFinder
import org.openrepose.framework.test.ReposeValveTest
import org.rackspace.deproxy.Deproxy
import spock.lang.Shared

abstract class TwoNodeRateLimitingSpec extends ReposeValveTest {
    @Shared
    String secondEndpoint

    protected void startCluster(boolean globalLimits) {
        deproxy = new Deproxy()
        deproxy.addEndpoint(properties.targetPort)
        def params = properties.defaultTemplateParams + [
            reposePort2: PortFinder.instance.getNextOpenPort(),
            distDatastorePort: PortFinder.instance.getNextOpenPort(),
            distDatastorePort2: PortFinder.instance.getNextOpenPort()
        ]
        secondEndpoint = "http://localhost:${params.reposePort2}"
        repose.configurationProvider.applyConfigs('common', params)
        repose.configurationProvider.applyConfigs('features/filters/ratelimiting/twonodes', params)
        if (globalLimits) {
            repose.configurationProvider.applyConfigs('features/filters/ratelimiting/globalratelimit', params)
        }
        repose.start(nodeId: 'dd-node-1')
        repose.waitForNon500FromUrl(reposeEndpoint)
    }

    def "a user who reaches the limit on the first node is blocked on the second"() {
        given:
        def headers = ['X-PP-User': 'user', 'X-PP-Groups': 'customer']
        RateLimitMeasurementUtilities.exhaustLimit(5) {
            deproxy.makeRequest(url: reposeEndpoint, headers: headers)
        }

        when:
        def chain = deproxy.makeRequest(url: secondEndpoint, headers: headers)

        then:
        chain.receivedResponse.code == '413'
        chain.handlings.isEmpty()
    }
}
