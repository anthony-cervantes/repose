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
class DistDatastoreServiceGetTest extends DistDatastoreSpec {
    def "GET with no key returns the datastore's invalid key response"() {
        when:
        def response = request('GET', '')

        then:
        response.code == '404'
        response.body.toString().contains('Cache key specified is invalid')
    }

    def "GET rejects an ambiguous path before it reaches the cache"() {
        when:
        def response = request('GET', '////////' + key)

        then:
        response.code == '400'
        response.body.toString().contains('Ambiguous URI empty segment')
    }

    def "GET with an oversized key returns 414"() {
        expect:
        request('GET', 'A' * 2_097_139).code == '414'
    }

    def "GET returns 404 when the time to live expires"() {
        expect:
        verifyExpiration(serializer.writeObject('foo'), 2)
    }
}
