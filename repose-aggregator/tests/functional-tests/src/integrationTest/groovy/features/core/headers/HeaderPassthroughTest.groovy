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
package features.core.headers

import org.apache.http.client.methods.HttpGet
import org.apache.http.impl.client.HttpClients
import org.rackspace.deproxy.MessageChain
import org.rackspace.deproxy.Response
import spock.lang.Tag

import static jakarta.servlet.http.HttpServletResponse.SC_OK
import static java.nio.charset.StandardCharsets.ISO_8859_1
import static java.nio.charset.StandardCharsets.UTF_8
import static org.rackspace.deproxy.Deproxy.REQUEST_ID_HEADER_NAME
import static org.openrepose.commons.utils.http.CommonHttpHeader.VIA

@Tag("scaffold.category.Core")
class HeaderPassthroughTest extends HeaderHandlingSpec {
    private static final List<String> VIA_VALUES = [
        "HTTP/2.0 pseudonym",
        "HTTP/2.0 pseudonym (this, is, a, comment)",
        "1.0 fred, 1.1 nowhere.com (Apache/1.1)",
        "1.0 ricky, 1.1 ethel, 1.1 fred, 1.0 lucy",
        "1.0 ricky, 1.1 mertz, 1.0 lucy"
    ]

    // Hop-by-hop fields are consumed by the proxy. These end-to-end fields must
    // reach their destination with the original commas, spaces and quoting.
    private static List<List<String>> commonHeaders() {
        def headers = [
            ["Accept", "text/plain"],
            ["Accept", "text/plain, *"],
            ["Accept", "text/plain;q=0.2, application/xml;q=0.8"],
            ["Accept", "text/plain, application/xml, application/json"],
            ["Accept-Charset", "ISO-8859-1"],
            ["Accept-Charset", "ISO-8859-1, *"],
            ["Accept-Charset", "US_ASCII, *"],
            ["Accept-Charset", "UTF-8, US-ASCII, ISO-8859-1"],
            ["Accept-Language", "*"],
            ["Accept-Language", "en-US, *"],
            ["Accept-Language", "en-US, en-gb"],
            ["Accept-Language", "da, en-gb;q=0.8, en;q=0.7"],
            ["Accept-Language", "en, en-US, en-cockney, i-cherokee, x-pig-latin"],
            ["Allow", ""],
            ["Allow", "GET"],
            ["Allow", "GET, OPTIONS"],
            ["Allow", "GET, POST, PUT, DELETE"],
            ["Cache-Control", "no-cache"],
            ["Cache-Control", "max-age = 3600, max-stale"],
            ["Cache-Control", "max-age = 3600, max-stale = 2500, no-transform"],
            ["Content-Encoding", "identity"],
            ["Content-Encoding", "identity, identity"],
            ["Content-Encoding", "identity, identity, identity"],
            ["Content-Language", "da"],
            ["Content-Language", "mi, en"],
            ["Content-Language", "en, en-US, en-cockney, i-cherokee, x-pig-latin"],
            ["Pragma", "no-cache"],
            ["Pragma", "no-cache, x-pragma"],
            ["Pragma", "no-cache, x-pragma-1, x-pragma-2"],
            ["Warning", "199 fred \"Misc. warning\""],
            ["Warning", "199 fred \"Misc. warning\", 199 ethel \"Another warning\""],
            ["WWW-Authenticate", "Basic QWxhZGRpbjpvcGVuIHNlc2FtZQ=="],
            ["WWW-Authenticate", "Basic QWxhZGRpbjpvcGVuIHNlc2FtZQ==, Basic QWxhZGRpbjpwbGVhc2U/Cg=="],
            ["Accept-Encoding", "identity"],
            ["Accept-Encoding", "*"],
            ["Accept-Encoding", "compress, gzip"],
            ["Accept-Encoding", "gzip;q=1.0, identity;q=0.5, *;q=0"],
            ["Accept-Encoding", "gzip;q=0.9, identity;q=0.5, *;q=0.1"],
            ["Accept-Encoding", "gzip;q=0.9, *;q=0.1, identity;q=0.5"],
            ["Accept-Encoding", "identity;q=0.5, gzip;q=0.9, *;q=0.1"],
            ["Accept-Encoding", "gzip;q=0.9, identity;q=0.5"],
            ["Accept-Encoding", "gzip;q=0.9, identity;q=0.5 *;q=0.6"],
            ["Accept-Encoding", "gzip;foo=bar"],
            ["Accept-Encoding", "gzip;q=0.9;foo=bar"],
            ["Accept-Encoding", ""],
            ["User-Agent", "Mozilla/5.0 (Macintosh; Intel Mac OS X 10.7; rv:23.0) Gecko/20100101 Firefox/23.0"],
            ["Accept-Ranges", "bytes, something"],
            ["Content-type", "text/plain, application/json"],
            ["If-Match", "entity-tag-1, entity-tag-2"],
            ["If-None-Match", "entity-tag-1, entity-tag-2"],
            ["Vary", "header-1, header-2, header-3"],
            ["Vary", "header-1;foo=bar"],
            ["X-PP-Groups", "group1"],
            ["X-PP-Groups", "group1;q=0.7"],
            ["X-PP-Groups", "group1;foo=bar"],
            ["X-PP-Groups", "group1,group2"],
            ["X-PP-Groups", "group1,group2,group3"],
            ["X-PP-Roles", "group1"],
            ["X-PP-Roles", "group1,group2"],
            ["X-PP-Roles", "group1,group2,group3"],
            ["X-PP-Roles", "group1;q=0.7"],
            ["X-PP-Roles", "group1;foo=bar"],
            ["X-Random-Header", "Value1,Value2"]
        ]
        // Empty, every visible ASCII character and internal space/tab (RFC 9110 §5.5).
        def values = ['', 'a a', 'a\ta', 'aa'] + (0x21..0x7e).collect { (it as char).toString() }
        return headers + values.collect { ['Test-Header', it] }
    }

    def "forward a single #headerName field from the client without splitting its value"() {
        when:
        def chain = deproxy.makeRequest(url: reposeEndpoint, headers: ['Content-Length': '0', (headerName): headerValue])

        then:
        chain.receivedResponse.code.toInteger() == SC_OK
        chain.handlings.size() == 1
        chain.handlings.first().request.headers.findAll(headerName) == [headerValue]

        where:
        [headerName, headerValue] << commonHeaders() + [
            ["user-agent", "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_8_4) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/29.0.1547.65 Safari/537.36"],
            ["Server", "ServerSoft/1.2.3 libwww/9.53.7b2 (comment, comment, comment)"],
            ["x-pp-user", "usertest1, usertest2, usertest3"]
        ]
    }

    def "forward a single #headerName field from the origin without splitting its value"() {
        when:
        def chain = deproxy.makeRequest(url: reposeEndpoint, defaultHandler: {
            new Response(SC_OK, null, ['Content-Length': '0', (headerName): headerValue])
        })

        then:
        chain.receivedResponse.code.toInteger() == SC_OK
        chain.handlings.size() == 1
        chain.receivedResponse.headers.findAll(headerName) == [headerValue]

        where:
        [headerName, headerValue] << commonHeaders()
    }

    def "retain the client Via field and add a separate Repose field"() {
        when:
        def chain = deproxy.makeRequest(url: reposeEndpoint, headers: [(VIA): value])

        then:
        chain.receivedResponse.code.toInteger() == SC_OK
        chain.handlings.size() == 1
        chain.handlings.first().request.headers.findAll(VIA) == [
            value, "1.1 localhost:$properties.reposePort (Repose/$properties.reposeVersion)".toString()
        ]

        where:
        value << VIA_VALUES
    }

    def "append the Repose identifier to the origin Via field"() {
        when:
        def chain = deproxy.makeRequest(url: reposeEndpoint, defaultHandler: {
            new Response(SC_OK, null, [(VIA): value])
        })

        then:
        chain.receivedResponse.code.toInteger() == SC_OK
        chain.handlings.size() == 1
        chain.receivedResponse.headers.findAll(VIA) == ["$value, 1.1 Repose (Repose/$properties.reposeVersion)".toString()]

        where:
        value << VIA_VALUES
    }

    def "preserve opaque bytes in the origin response field"() {
        given:
        // RFC 9110 §5.5 allows obs-text (0x80-0xff). Deproxy writes UTF-8 but
        // cannot read those octets back. Apache's Latin-1 view preserves each byte.
        String id = UUID.randomUUID().toString()
        def chain = new MessageChain()
        chain.defaultHandler = { new Response(SC_OK, null, ['Test-Header': value]) }
        def request = new HttpGet(reposeEndpoint)
        request.addHeader(REQUEST_ID_HEADER_NAME, id)
        def client = HttpClients.createDefault()
        deproxy.addMessageChain(id, chain)

        when:
        def response = client.execute(request)

        then:
        response.statusLine.statusCode == SC_OK
        chain.handlings.size() == 1
        response.getHeaders('Test-Header').length == 1
        response.getFirstHeader('Test-Header').value.getBytes(ISO_8859_1).toList() == value.getBytes(UTF_8).toList()

        cleanup:
        response?.close()
        client.close()
        deproxy.removeMessageChain(id)

        where:
        value << ['\u00c0', 'caf\u00e9', '\u00ff']
    }
}
