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

import org.openrepose.framework.test.ReposeValveTest
import spock.lang.Unroll

import java.util.zip.DeflaterOutputStream
import java.util.zip.GZIPOutputStream

import static java.nio.charset.StandardCharsets.UTF_8

abstract class CompressionRequestSpec extends ReposeValveTest {
    static final String CONTENT = "Lorem ipsum dolor sit amet, consectetur adipiscing elit. Morbi pretium non mi ac " +
        "malesuada. Integer nec est turpis duis."
    static final byte[] GZIP = compress { new GZIPOutputStream(it) }
    static final byte[] DEFLATE = compress { new DeflaterOutputStream(it) }

    private static byte[] compress(Closure<OutputStream> encoder) {
        def buffer = new ByteArrayOutputStream()
        encoder(buffer).withCloseable { it.write(CONTENT.getBytes(UTF_8)) }
        buffer.toByteArray()
    }

    protected static String text(Object body) {
        body instanceof byte[] ? new String((byte[]) body, UTF_8) : body.toString()
    }

    @Unroll
    def "decode #encoding and remove Content-Encoding before forwarding"() {
        when:
        def chain = deproxy.makeRequest(url: reposeEndpoint, method: 'POST',
            headers: ['Content-Encoding': encoding], requestBody: body)

        then:
        chain.sentRequest.headers.contains('Content-Encoding')
        chain.sentRequest.body == body
        chain.receivedResponse.code == '200'
        chain.handlings.size() == 1
        !chain.handlings[0].request.headers.contains('Content-Encoding')
        text(chain.handlings[0].request.body) == CONTENT

        where:
        encoding   | body
        'gzip'     | GZIP
        'x-gzip'   | GZIP
        'deflate'  | DEFLATE
        'identity' | CONTENT
    }

    @Unroll
    def "a plain #format body sent as #encoding returns #status"() {
        when:
        def chain = deproxy.makeRequest(url: reposeEndpoint, method: 'POST',
            headers: ['Content-Encoding': encoding],
            requestBody: format == 'binary' ? CONTENT.getBytes(UTF_8) : CONTENT)

        then:
        chain.sentRequest.headers.contains('Content-Encoding')
        chain.handlings.size() == (encoding == 'identity' ? 1 : 0)
        chain.receivedResponse.code == status

        where:
        encoding   | status
        'gzip'     | '400'
        'x-gzip'   | '400'
        'deflate'  | '500'
        'identity' | '200'
        combined:
        format << ['text', 'binary']
    }
}
