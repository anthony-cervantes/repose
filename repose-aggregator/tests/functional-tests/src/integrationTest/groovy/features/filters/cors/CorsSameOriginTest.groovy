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
package features.filters.cors

import jakarta.ws.rs.core.MediaType
import org.apache.http.entity.ContentType
import org.apache.http.impl.client.CloseableHttpClient
import org.apache.http.impl.client.HttpClients
import org.apache.http.ssl.SSLContexts
import org.apache.http.util.EntityUtils
import org.openrepose.framework.test.PortFinder
import org.openrepose.framework.test.ReposeValveTest
import org.rackspace.deproxy.*
import spock.lang.Shared
import spock.lang.Tag

import static jakarta.servlet.http.HttpServletResponse.*
import static jakarta.ws.rs.core.HttpHeaders.CONTENT_TYPE
import static jakarta.ws.rs.core.HttpHeaders.HOST
import static org.openrepose.commons.utils.http.CommonHttpHeader.X_FORWARDED_HOST
import static org.openrepose.commons.utils.http.CorsHttpHeader.*

@Tag("scaffold.category.Filters")
class CorsSameOriginTest extends ReposeValveTest {
    private static final String RESPONSE_BODY = 'The fish flies at night.'
    private static final List CROSS_ORIGINS = [
        ['http', 'GET', '[2001:db8:cafe::34]:4444', 'http://[2001:db8:cafe::34]:4444'],
        ['https', 'HEAD', '[2001:db8:cafe::34]', 'https://[2001:db8:cafe::34]'],
        ['http', 'POST', '10.8.8.8:9090', 'http://10.8.8.8:9090'],
        ['https', 'PUT', '10.8.4.4', 'https://10.8.4.4'],
        ['http', 'PATCH', 'test.repose.site', 'http://test.repose.site'],
        ['https', 'DELETE', 'dev.repose.site:8443', 'https://dev.repose.site:8443'],
        ['http', 'TRACE', 'openrepose.com', 'http://test.repose.site'],
        ['https', 'OPTIONS', 'openrepose.com:9443', 'https://openrepose.com:9443']
    ]
    private static final List MALFORMED_ORIGINS = [
        'http://openrepose.org:not.an.int', 'https://:8443', ':::', 'http://2001:db8:cafe::34:8080'
    ]

    @Shared private String secureEndpoint
    @Shared private CloseableHttpClient client

    def setupSpec() {
        def port = PortFinder.instance.getNextOpenPort()
        secureEndpoint = "https://localhost:$port"
        def params = properties.defaultTemplateParams + [reposeSslPort: port]
        repose.configurationProvider.applyConfigs('common', params)
        repose.configurationProvider.applyConfigs('features/filters/cors/sameorigin', params)

        def keys = new File(repose.configDir, 'cors.p12')
        createCertificate(keys)
        def tls = SSLContexts.custom().loadTrustMaterial(keys, 'password'.toCharArray()).build()
        client = HttpClients.custom().setSSLContext(tls).build()
        ClientConnector connector = { Request request, boolean https, host, targetPort, RequestParams ignored ->
            def outbound = new DeproxyHttpRequest(request, https ? 'https' : 'http', host as String, targetPort)
            client.execute(outbound).withCloseable { response ->
                def body = response.entity ? EntityUtils.toString(response.entity) : null
                new Response(response.statusLine.statusCode, response.statusLine.reasonPhrase,
                    response.allHeaders.collect { new Header(it.name, it.value) }, body)
            }
        }

        deproxy = new Deproxy(null, connector)
        deproxy.addEndpoint(properties.targetPort, 'origin service')
        deproxy.defaultHandler = { Request request ->
            request.method == 'HEAD' ? new Response(SC_OK, null) :
                new Response(SC_OK, null, [(CONTENT_TYPE): MediaType.TEXT_PLAIN], RESPONSE_BODY)
        }
        repose.start()
    }

    def cleanupSpec() {
        client?.close()
    }

    // Jetty checks each HTTP Host against the certificate, even when the client connects to localhost.
    private static void createCertificate(File keys) {
        def names = ['localhost', 'openrepose.com', 'test.repose.site', 'dev.repose.site', 'origin.service',
                     'will.match', 'does.not.matter', 'www.rackspace.com', 'rackspace.com', 'www.openrepose.com',
                     'subdomain.openrepose.com', 'openrepose.org'].collect { "dns:$it" }
        names += ['127.0.0.1', '10.8.8.8', '10.8.4.4', '173.203.44.122', '2001:db8:cafe::34',
                  '2001:db8:cafe::17', '::2001:db8:cafe:17', '2001:db8:cafe:17::'].collect { "ip:$it" }
        def keytool = new File(System.getProperty('java.home'), 'bin/keytool')
        def process = new ProcessBuilder(keytool.path, '-genkeypair', '-alias', 'cors', '-keyalg', 'EC',
            '-dname', 'CN=localhost', '-ext', 'SAN=' + names.join(','), '-keystore', keys.path,
            '-storetype', 'PKCS12', '-storepass', 'password', '-validity', '2').redirectErrorStream(true).start()
        def output = process.inputStream.text
        assert process.waitFor() == 0: output
    }

    private MessageChain send(String scheme, String method, headers) {
        deproxy.makeRequest(url: scheme == 'https' ? secureEndpoint : reposeEndpoint, method: method, headers: headers)
    }

    private static void noCorsHeaders(Response response) {
        [ACCESS_CONTROL_ALLOW_ORIGIN, ACCESS_CONTROL_ALLOW_METHODS, ACCESS_CONTROL_ALLOW_CREDENTIALS,
         ACCESS_CONTROL_ALLOW_HEADERS, ACCESS_CONTROL_EXPOSE_HEADERS].each {
            assert response.headers.findAll(it).empty
        }
    }

    private static void verifyOriginResponse(MessageChain chain, String method, String allowedOrigin = null) {
        def response = chain.receivedResponse
        assert response.code as Integer == SC_OK
        assert chain.handlings.size() == 1
        if (allowedOrigin) {
            assert response.headers.getFirstValue(ACCESS_CONTROL_ALLOW_ORIGIN) == allowedOrigin
            assert response.headers.getFirstValue(ACCESS_CONTROL_ALLOW_CREDENTIALS) == 'true'
            assert response.headers.findAll(ACCESS_CONTROL_ALLOW_METHODS).empty
            assert response.headers.findAll(ACCESS_CONTROL_ALLOW_HEADERS).empty
        } else {
            noCorsHeaders(response)
        }
        assert response.headers.contains('Vary')
        if (method != 'HEAD') {
            assert ContentType.parse(response.headers.getFirstValue(CONTENT_TYPE)).mimeType == MediaType.TEXT_PLAIN
            assert response.body as String == RESPONSE_BODY
        }
    }

    def "skip CORS without Origin for #scheme #method with Host #host and forwarded host #forwardedHost"() {
        given:
        def headers = [(HOST): host]
        if (forwardedHost) headers[X_FORWARDED_HOST] = forwardedHost

        when:
        def chain = send(scheme, method, headers)

        then:
        verifyOriginResponse(chain, method)

        where:
        [scheme, method, host, forwardedHost] <<
                [["http", "https"],
                 ["GET", "HEAD", "POST", "PUT", "PATCH", "DELETE", "TRACE", "OPTIONS"],
                 ["openrepose.com", "openrepose.com:8080", "test.repose.site", "dev.repose.site:8443", "10.8.8.8", "10.8.4.4:9090", "[2001:db8:cafe::34]", "[2001:db8:cafe::34]:4444"],
                 [null, "test.repose.site", "dev.repose.site:8080, test.repose.site", "10.8.8.8", "10.8.4.4:9090", "[2001:db8:cafe::34]", "[2001:db8:cafe::34]:4444"]]
                        .combinations()
    }

    def "a different forwarded host makes #method from #origin cross-origin"() {
        when:
        def chain = send(scheme, method, [(HOST): host, (ORIGIN): origin, (X_FORWARDED_HOST): 'will.not.match:3030'])

        then:
        verifyOriginResponse(chain, method, origin)

        where:
        [scheme, method, host, origin] << CROSS_ORIGINS
    }

    def "answer the preflight for #method from #origin on a different forwarded host"() {
        when:
        def chain = send(scheme, 'OPTIONS', [(HOST): host, (ORIGIN): origin, (X_FORWARDED_HOST): 'will.not.match:3030',
                                             (ACCESS_CONTROL_REQUEST_METHOD): method])

        then:
        chain.receivedResponse.code as Integer == SC_OK
        chain.handlings.empty
        def headers = chain.receivedResponse.headers
        headers.getFirstValue(ACCESS_CONTROL_ALLOW_ORIGIN) == origin
        headers.findAll(ACCESS_CONTROL_ALLOW_METHODS).size() == 1
        headers.getFirstValue(ACCESS_CONTROL_ALLOW_METHODS).tokenize(',').contains(method)
        headers.getFirstValue(ACCESS_CONTROL_ALLOW_CREDENTIALS) == 'true'
        headers.findAll(ACCESS_CONTROL_ALLOW_HEADERS).empty
        headers.findAll(ACCESS_CONTROL_EXPOSE_HEADERS).empty
        headers.findAll('Vary')*.toLowerCase() == ['origin', 'access-control-request-headers', 'access-control-request-method']

        where:
        [scheme, method, host, origin] << CROSS_ORIGINS
    }

    def "use only the first forwarded host in #forwardedHost"() {
        given:
        def headers = [new Header(HOST, 'will.never.match:9999'), new Header(ORIGIN, 'http://not.cors.allowed:7777')] +
            forwardedHost.collect { new Header(X_FORWARDED_HOST, it) }

        when:
        def chain = send('http', 'GET', headers)

        then:
        chain.receivedResponse.code as Integer == responseCode
        chain.handlings.size() == (responseCode == SC_OK ? 1 : 0)
        noCorsHeaders(chain.receivedResponse)
        chain.receivedResponse.headers.contains('Vary')

        where:
        responseCode | forwardedHost
        SC_OK        | ["not.cors.allowed:7777, some.other.host:4567"]
        SC_OK        | ["not.cors.allowed:7777", "some.other.host:4567"]
        SC_OK        | ["not.cors.allowed:7777, some.other.host:4567", "even.another.host"]
        SC_OK        | ["not.cors.allowed:7777, some.other.host:4567", "even.another.host, yet.another.host:555"]
        SC_FORBIDDEN | ["some.other.host:4567, not.cors.allowed:7777"]
        SC_FORBIDDEN | ["some.other.host:4567", "not.cors.allowed:7777"]
        SC_FORBIDDEN | ["some.other.host:4567, even.another.host", "not.cors.allowed:7777"]
        SC_FORBIDDEN | ["some.other.host:4567, even.another.host", "not.cors.allowed:7777, yet.another.host:555"]
        SC_FORBIDDEN | ["some.other.host:4567, even.another.host", "yet.another.host:555, not.cors.allowed:7777"]
    }

    def "accept a trailing colon in forwarded host #forwardedHost for #origin"() {
        when:
        def chain = send(scheme, method, [(X_FORWARDED_HOST): forwardedHost, (ORIGIN): origin, (HOST): 'origin.service:9090'])

        then:
        verifyOriginResponse(chain, method)

        where:
        scheme  | method    | forwardedHost          | origin
        "http"  | "GET"     | "[2001:db8:cafe::34]:" | "http://[2001:db8:cafe::34]:80"
        "https" | "PATCH"   | "[2001:db8:cafe::34]:" | "https://[2001:db8:cafe::34]:443"
        "http"  | "POST"    | "10.8.8.8:"            | "http://10.8.8.8:80"
        "https" | "PUT"     | "10.8.4.4:"            | "https://10.8.4.4:443"
        "http"  | "TRACE"   | "cors.not.allowed:"    | "http://cors.not.allowed:80"
        "https" | "OPTIONS" | "cors.not.allowed:"    | "https://cors.not.allowed:443"
    }

    def "ignore malformed forwarded host #forwardedHost over #scheme"() {
        when:
        def chain = send(scheme, 'GET', [(X_FORWARDED_HOST): forwardedHost, (ORIGIN): "$scheme://will.match:80", (HOST): 'will.match:80'])

        then:
        verifyOriginResponse(chain, 'GET')

        where:
        [scheme, forwardedHost] <<
                [["http", "https"],
                 ["openrepose.org:not.an.int", ":8443", ":::", "2001:db8:cafe::34:8080"]]
                        .combinations()
    }

    def "reject a malformed Host #host over #scheme"() {
        when:
        def chain = send(scheme, 'GET', [(HOST): host])

        then:
        chain.receivedResponse.code as Integer == SC_BAD_REQUEST
        chain.handlings.empty
        noCorsHeaders(chain.receivedResponse)

        where:
        [scheme, host] << [["http", "https"], ["openrepose.org:not.an.int", "ends.with.colon:"]].combinations()
    }

    def "reject an invalid Origin #origin over #scheme"() {
        when:
        def chain = send(scheme, 'GET', [(ORIGIN): origin])

        then:
        chain.receivedResponse.code as Integer == SC_BAD_REQUEST
        chain.handlings.empty
        noCorsHeaders(chain.receivedResponse)
        ContentType.parse(chain.receivedResponse.headers.getFirstValue(CONTENT_TYPE)).mimeType == MediaType.TEXT_PLAIN
        chain.receivedResponse.body as String == 'Bad Origin header'
        chain.receivedResponse.headers.contains('Vary')

        where:
        [scheme, origin] << [['http', 'https'], MALFORMED_ORIGINS].combinations()
    }

    def "forbid preflight requests from an unlisted Origin #origin over #scheme"() {
        when:
        def chain = send(scheme, 'OPTIONS', [(HOST): 'does.not.matter:3030', (ORIGIN): origin, (ACCESS_CONTROL_REQUEST_METHOD): 'PATCH'])

        then:
        chain.receivedResponse.code as Integer == SC_FORBIDDEN
        chain.handlings.empty
        noCorsHeaders(chain.receivedResponse)
        chain.receivedResponse.headers.contains('Vary')

        where:
        [scheme, origin] << [['http', 'https'], MALFORMED_ORIGINS].combinations()
    }

    def "treat #scheme #host and #origin as the same origin"() {
        expect:
        verifyOriginResponse(send(scheme, 'GET', [(ORIGIN): origin, (HOST): host]), 'GET')
        verifyOriginResponse(send(scheme, 'GET', [(ORIGIN): origin, (X_FORWARDED_HOST): host]), 'GET')

        where:
        [scheme, host, origin] << matchingOrigins()
    }

    private static List matchingOrigins() {
        def ipv6 = [
            ['[2001:db8:cafe::17]', '[2001:db8:cafe::17]'],
            ['[2001:db8:cafe::17]', '[2001:db8:cafe:0:0:0:0:17]'],
            ['[2001:db8:cafe::17]', '[2001:0db8:cafe:0000:0000:0000:0000:0017]'],
            ['[2001:db8:cafe::17]', '[2001:0db8:CAFE:0000:0000:0000:0000:0017]'],
            ['[::2001:db8:cafe:17]', '[::2001:db8:cafe:17]'],
            ['[::2001:db8:cafe:17]', '[0:0:0:0:2001:db8:cafe:17]'],
            ['[::2001:db8:cafe:17]', '[0000:0:0000:0:2001:0db8:cafe:017]'],
            ['[::2001:db8:cafe:17]', '[0000:0000:0000:0000:2001:0db8:cafe:0017]'],
            ['[::2001:db8:cafe:17]', '[0000:0000:0000:0000:2001:0db8:CAFE:0017]'],
            ['[2001:db8:cafe:17::]', '[2001:db8:cafe:17::]'],
            ['[2001:db8:cafe:17::]', '[2001:db8:cafe:17:0:0:0:0]'],
            ['[2001:db8:cafe:17::]', '[2001:0db8:cafe:0017:0000:0000:0000:0000]'],
            ['[2001:db8:cafe:17:0:0:0:0]', '[2001:db8:cafe:17::]'],
            ['[2001:0db8:cafe:0017:0000:0000:0000:0000]', '[2001:db8:cafe:17::]'],
            ['[2001:0db8:cafe:0017:0000:0000:0000:0000]', '[2001:db8:cafe:17:0:0:0:0]'],
            ['[2001:0db8:cafe:0017:0000:0000:0000:0000]', '[2001:0db8:cafe:0017:0000:0000:0000:0000]'],
            ['[2001:0db8:CAFE:0017:0000:0000:0000:0000]', '[2001:0db8:cafe:0017:0000:0000:0000:0000]']
        ]
        def cases = []
        ['http': 80, 'https': 443].each { scheme, port ->
            String domain = 'www.rackspace.com'
            [domain, 'WWW.rackspace.com', 'www.RACKspace.com'].each {
                cases << [scheme, "$domain:7070", "$scheme://$it:7070"]
            }
            ['WWW.rackspace.com', 'www.rackSPACE.com'].each {
                cases << [scheme, "$it:7070", "$scheme://$domain:7070"]
            }
            [scheme.toUpperCase(), scheme.capitalize()].each {
                cases << [scheme, "$domain:7070", "$it://$domain:7070"]
            }

            def defaults = [[domain, domain], ['173.203.44.122', '173.203.44.122']]
            (defaults + ipv6).each { host, origin ->
                cases << [scheme, host, "$scheme://$origin"]
                cases << [scheme, host, "$scheme://$origin:"]
            }
            (defaults + ipv6.take(3)).each { host, origin ->
                cases << [scheme, "$host:$port", "$scheme://$origin"]
                cases << [scheme, host, "$scheme://$origin:$port"]
                cases << [scheme, "$host:$port", "$scheme://$origin:$port"]
            }
            ipv6.each { host, origin ->
                cases << [scheme, "$host:5555", "$scheme://$origin:5555"]
            }
        }
        cases
    }

    def "treat #scheme #host and #origin as different origins"() {
        expect:
        verifyOriginResponse(send(scheme, 'GET', [(ORIGIN): origin, (HOST): host]), 'GET', origin)
        verifyOriginResponse(send(scheme, 'GET', [(ORIGIN): origin, (X_FORWARDED_HOST): host]), 'GET', origin)

        where:
        scheme  | host                            | origin
        // different subdomains are considered different origins
        "http"  | "www.openrepose.com:8080"       | "http://openrepose.com:8080"
        "http"  | "subdomain.openrepose.com:8080" | "http://openrepose.com:8080"
        "http"  | "test.repose.site:8080"         | "http://dev.repose.site:8080"
        "https" | "www.openrepose.com:8080"       | "https://openrepose.com:8080"
        "https" | "subdomain.openrepose.com:8080" | "https://openrepose.com:8080"
        "https" | "test.repose.site:8443"         | "https://dev.repose.site:8443"
        // different ports are considered different origins
        "http"  | "openrepose.com:1111"           | "http://openrepose.com:2222"
        "http"  | "openrepose.com"                | "http://openrepose.com:3333"
        "http"  | "openrepose.com"                | "http://openrepose.com:443"
        "https" | "openrepose.com:1111"           | "https://openrepose.com:2222"
        "https" | "openrepose.com"                | "https://openrepose.com:3333"
        "https" | "openrepose.com"                | "https://openrepose.com:80"
        // different host names and TLDs are considered different origins
        "http"  | "rackspace.com:8080"            | "http://openrepose.com:8080"
        "http"  | "openrepose.org:8080"           | "http://openrepose.com:8080"
        "https" | "rackspace.com:8080"            | "https://openrepose.com:8080"
        "https" | "openrepose.org:8080"           | "https://openrepose.com:8080"
        // different schemes are considered different origins
        "http"  | "openrepose.com:8080"           | "https://openrepose.com:8080"
        "https" | "openrepose.com:8080"           | "http://openrepose.com:8080"
    }
}
