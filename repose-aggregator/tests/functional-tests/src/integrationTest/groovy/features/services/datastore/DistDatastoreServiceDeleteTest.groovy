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

import spock.lang.Tag

@Tag("scaffold.category.Services")
class DistDatastoreServiceDeleteTest extends DistDatastoreSpec {
    def "DELETE removes a stored object and returns no content"() {
        expect:
        verifyDeletion(serializer.writeObject('test body'), ['X-TTL': '10'])
    }

    def "DELETE is idempotent for a missing key"() {
        expect:
        request('DELETE').code == '204'
    }

    def "DELETE outside the datastore returns 404"() {
        expect:
        deproxy.makeRequest(method: 'DELETE', url: distDatastoreEndpoint + '/invalid/target',
                headers: ['X-TTL': '10']).receivedResponse.code == '404'
    }

    def "DELETE rejects an ambiguous path before it reaches the cache"() {
        when:
        def response = request('DELETE', '////////' + key)

        then:
        response.code == '400'
        response.body == ''
    }
}
