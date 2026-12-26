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
package features.filters.compression

import spock.lang.Tag
import org.openrepose.framework.test.ReposeValveTest
import org.rackspace.deproxy.Deproxy
import org.rackspace.deproxy.Response
import spock.lang.Unroll

import static features.filters.compression.CompressionRequestSpec.*

@Tag("scaffold.category.Filters")
class CompressionBinaryTest extends ReposeValveTest {

    def setupSpec() {
        deproxy = new Deproxy()
        deproxy.addEndpoint(properties.targetPort)

        def params = properties.defaultTemplateParams
        repose.configurationProvider.applyConfigs("common", params)
        repose.configurationProvider.applyConfigs("features/filters/compression", params)
        repose.configurationProvider.applyConfigs("features/filters/compression/binary", params)
        repose.start()
    }

    // The add-header filter sets Content-Encoding to identity after compression.
    // This lets the client compare the wire bytes without auto-decompression.
    @Unroll
    def "a GET with Accept-Encoding #encoding returns the expected wire bytes"() {
        when:
        def chain = deproxy.makeRequest(url: reposeEndpoint, method: 'GET',
            headers: ['Content-Length': '0', 'Accept-Encoding': encoding],
            defaultHandler: { new Response(200, 'OK', [:], CONTENT) })

        then:
        chain.handlings.size() == 1
        chain.handlings[0].response.body == CONTENT
        chain.receivedResponse.code == '200'
        chain.receivedResponse.headers.getFirstValue('Content-Encoding') == 'identity'
        chain.receivedResponse.body == expected

        where:
        encoding   | expected
        'gzip'     | GZIP
        'x-gzip'   | GZIP
        'deflate'  | DEFLATE
        'identity' | CONTENT
    }
}
