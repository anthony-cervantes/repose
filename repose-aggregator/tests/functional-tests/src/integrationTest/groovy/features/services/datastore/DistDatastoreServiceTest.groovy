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

import org.openrepose.core.services.datastore.types.StringValue
import org.rackspace.deproxy.MessageChain
import spock.lang.Tag

@Tag("scaffold.category.Services")
class DistDatastoreServiceTest extends DistDatastoreSpec {
    def "Repose forwards traffic when the distributed datastore is configured"() {
        when:
        def mc = deproxy.makeRequest(url: reposeEndpoint + '/cluster', headers: ['x-trace-request': 'true'])

        then:
        mc.receivedResponse.code == '200'
        mc.handlings.size() == 1
    }

    def "TRACE is rejected"() {
        expect:
        request('TRACE', key, serializer.writeObject(new StringValue.Patch('test data')), ['X-TTL': '5']).code == '405'
    }

    def "PATCH creates a new object"() {
        expect:
        request('PATCH', key, serializer.writeObject(new StringValue.Patch('test data')), ['X-TTL': '5']).code == '200'
    }

    def "PATCH returns the same value as a subsequent GET"() {
        given:
        def headers = ['X-TTL': '5']
        def original = serializer.writeObject(new StringValue.Patch('original value'))
        def appended = serializer.writeObject(new StringValue.Patch(' patched on value'))

        when:
        def created = request('PATCH', key, original, headers)
        def patched = request('PATCH', key, appended, headers)
        def retrieved = request('GET', key, null, headers)

        then:
        created.code == '200'
        patched.code == '200'
        retrieved.code == '200'
        serializer.readObject(patched.body as byte[]).value == 'original value patched on value'
        serializer.readObject(retrieved.body as byte[]).value == 'original value patched on value'
    }

    def "PUT accepts a typed object"() {
        expect:
        request('PUT', key, serializer.writeObject(new StringValue('test data')), ['X-TTL': '5']).code == '202'
    }

    def "typed objects respect their time to live"() {
        expect:
        verifyExpiration(serializer.writeObject(new StringValue('test data')), 5)
    }

    def "typed objects can be removed with a lowercase TTL header"() {
        expect:
        verifyDeletion(serializer.writeObject(new StringValue('test data')), ['x-ttl': '1000'])
    }

    def "Should not split request headers according to rfc"() {
        def userAgentValue = "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_8_4) " +
                "AppleWebKit/537.36 (KHTML, like Gecko) Chrome/29.0.1547.65 Safari/537.36"
        def reqHeaders =
                [
                        "user-agent": userAgentValue,
                        "x-pp-user" : "usertest1, usertest2, usertest3",
                        "accept"    : "application/xml;q=1 , application/json;q=0.5"
                ]

        when: "User sends a request through repose"
        MessageChain mc = deproxy.makeRequest(url: reposeEndpoint + "/test", method: 'GET', headers: reqHeaders)

        then:
        mc.handlings.size() == 1
        mc.handlings[0].request.getHeaders().findAll("user-agent").size() == 1
        mc.handlings[0].request.headers['user-agent'] == userAgentValue
        mc.handlings[0].request.getHeaders().findAll("x-pp-user").size() == 1
        mc.handlings[0].request.getHeaders().findAll("accept").size() == 1
    }
}
