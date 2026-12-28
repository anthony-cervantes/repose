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

import org.rackspace.deproxy.Response

abstract class DistDatastoreWriteSpec extends DistDatastoreSpec {
    private static final int MAX_BYTES = 2 * 1024 * 1024

    abstract String getWriteMethod()
    abstract String getSuccessCode()
    abstract byte[] encode(String value)
    abstract String decode(byte[] body)

    Response write(String value, String objectKey = key, Map headers = ['X-TTL': '10']) {
        request(writeMethod, objectKey, encode(value), headers)
    }

    String readValue() {
        def response = request('GET')
        assert response.code == '200'
        decode(response.body as byte[])
    }

    def "a new object can be written and read"() {
        expect:
        write('test data').code == successCode
        readValue() == 'test data'
    }

    def "query parameters do not become part of the key"() {
        expect:
        write('test data', key + '?foo=bar').code == successCode
        readValue() == 'test data'
    }

    def "the time to live header is optional"() {
        expect:
        write('test data', key, [:]).code == successCode
        readValue() == 'test data'
    }

    def "an empty string round trips"() {
        expect:
        write('').code == successCode
        readValue() == ''
    }

    def "writing without a key returns an explicit error"() {
        when:
        def response = write('test data', '')

        then:
        response.code == '400'
        response.body.toString().contains('Cache key specified is invalid')
    }

    def "the datastore rejects an invalid key and stores nothing for #invalidKey"() {
        expect:
        write('test data', invalidKey).code == '400'

        when:
        def response = request('GET', invalidKey)

        then:
        response.code == '404'
        response.body.toString().contains('Cache key specified is invalid')

        where:
        invalidKey << ['foo/bar/?assd=adff', 'foo', UUID.randomUUID().toString() + 'a', '', '%20foo%20']
    }

    def "Jetty rejects #reason on both reads and writes"() {
        when:
        def written = write('test data', path)
        def read = request('GET', path)

        then:
        written.code == '400'
        written.body == ''
        read.code == '400'
        read.body.toString().contains(reason)

        where:
        path                                      | reason
        UUID.randomUUID().toString() + '///'      | 'Ambiguous URI empty segment'
        '////////' + UUID.randomUUID().toString() | 'Ambiguous URI empty segment'
        '%2F%2D%20'                               | 'Ambiguous URI path separator'
    }

    def "a serialized object below two MiB round trips"() {
        given:
        def content = 'A' * (MAX_BYTES - 1_013)
        def bytes = encode(content)
        assert bytes.length < MAX_BYTES

        expect:
        request(writeMethod, key, bytes).code == successCode
        readValue() == content
    }

    def "a serialized object above two MiB is rejected and cannot be read"() {
        given:
        def bytes = encode('A' * MAX_BYTES)
        assert bytes.length > MAX_BYTES

        when:
        def response = request(writeMethod, key, bytes)

        then:
        response.code == '413'
        response.body.toString().contains('Object is too large to store into the cache')
        request('GET').code == '404'
    }
}
