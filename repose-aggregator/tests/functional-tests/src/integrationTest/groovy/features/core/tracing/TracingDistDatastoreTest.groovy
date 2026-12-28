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
package features.core.tracing

import features.services.datastore.DistDatastoreSpec
import org.openrepose.core.services.datastore.types.StringValue
import org.rackspace.deproxy.Response
import spock.lang.Tag

@Tag("scaffold.category.Core")
class TracingDistDatastoreTest extends DistDatastoreSpec {
    @Override
    protected void configureDatastore(Map params) {
        // Enable trace logging, then use the datastore model without an identity filter.
        repose.configurationProvider.applyConfigs('features/core/tracing', params)
        super.configureDatastore(params)
    }

    private Response tracedRequest(String method, String objectKey, byte[] body = null) {
        def traceId = "$method-${UUID.randomUUID()}"
        def response = request(method, objectKey, body, ['X-TTL': '10', 'X-Trans-Id': traceId])
        assert reposeLogSearch.awaitByString("Trans-Id:$traceId - .*SERVICING DISTDATASTORE REQUEST\$").size() == 1
        response
    }

    def "a request without a key still logs its trace ID"() {
        expect:
        tracedRequest('GET', '').code == '404'
    }

    def "PUT, GET and DELETE each log their own trace ID"() {
        given:
        def body = serializer.writeObject(new StringValue('test data'))

        when:
        def written = tracedRequest('PUT', key, body)

        then:
        written.code == '202'
        written.body == ''

        when:
        def found = tracedRequest('GET', key)

        then:
        found.code == '200'
        found.body == body

        when:
        def deleted = tracedRequest('DELETE', key)

        then:
        deleted.code == '204'
        deleted.body == ''
    }
}
