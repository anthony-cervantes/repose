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

import org.openrepose.commons.utils.io.ObjectSerializer
import org.openrepose.framework.test.PortFinder
import org.openrepose.framework.test.ReposeValveTest
import org.rackspace.deproxy.Deproxy
import org.rackspace.deproxy.Response
import spock.lang.Shared
import spock.util.concurrent.PollingConditions

abstract class DistDatastoreSpec extends ReposeValveTest {
    private static final String OBJECT_PATH = '/powerapi/dist-datastore/objects/'

    @Shared
    String distDatastoreEndpoint
    final ObjectSerializer serializer = new ObjectSerializer(getClass().classLoader)
    final String key = UUID.randomUUID().toString()

    def setupSpec() {
        deproxy = new Deproxy()
        deproxy.addEndpoint(properties.targetPort)
        def params = properties.defaultTemplateParams + [
                datastorePort1: PortFinder.instance.nextOpenPort,
                datastorePort2: PortFinder.instance.nextOpenPort
        ]
        distDatastoreEndpoint = "http://localhost:${params.datastorePort1}"
        repose.configurationProvider.applyConfigs('common', params)
        configureDatastore(params)
        repose.start([clusterId: 'repose', nodeId: 'nofilters'])
        repose.waitForNon500FromUrl(reposeEndpoint, 120)
    }

    protected void configureDatastore(Map params) {
        repose.configurationProvider.applyConfigs('features/services/datastore', params)
    }

    Response request(String method, String objectKey = key, byte[] body = null, Map headers = ['X-TTL': '10']) {
        def args = [method: method, url: distDatastoreEndpoint, path: OBJECT_PATH + objectKey, headers: headers]
        if (body != null) {
            args.requestBody = body
        }
        def response = deproxy.makeRequest(args).receivedResponse
        assert response.headers.getCountByName('Server') == 0
        response
    }

    void verifyExpiration(byte[] body, int seconds) {
        assert request('PUT', key, body, ['X-TTL': seconds.toString()]).code == '202'
        def current = request('GET')
        assert current.code == '200'
        assert current.body == body
        new PollingConditions(timeout: seconds + 5, initialDelay: seconds, delay: 0.2).eventually {
            assert request('GET').code == '404'
        }
    }

    void verifyDeletion(byte[] body, Map headers) {
        def created = request('PUT', key, body, headers)
        assert created.code == '202'
        assert created.body == ''

        def found = request('GET', key, null, headers)
        assert found.code == '200'
        assert found.body == body

        def deleted = request('DELETE', key, null, headers)
        assert deleted.code == '204'
        assert deleted.body == ''

        def missing = request('GET', key, null, headers)
        assert missing.code == '404'
        assert missing.body == ''
    }
}
