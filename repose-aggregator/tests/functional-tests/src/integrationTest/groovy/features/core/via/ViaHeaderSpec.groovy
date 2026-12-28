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

package features.core.via

import org.apache.http.HttpVersion
import org.apache.http.client.methods.HttpGet
import org.apache.http.impl.client.HttpClients
import org.openrepose.framework.test.ReposeValveTest
import org.openrepose.framework.test.server.CustomizableSocketServerConnector
import org.rackspace.deproxy.Deproxy
import org.rackspace.deproxy.Endpoint
import org.rackspace.deproxy.MessageChain
import org.rackspace.deproxy.Response
import spock.lang.Shared

import static jakarta.servlet.http.HttpServletResponse.SC_OK
import static org.openrepose.framework.test.server.CustomizableSocketServerConnector.HTTP_1_0
import static org.openrepose.framework.test.server.CustomizableSocketServerConnector.HTTP_1_1
import static org.rackspace.deproxy.Deproxy.REQUEST_ID_HEADER_NAME
import static org.springframework.http.HttpHeaders.VIA

abstract class ViaHeaderSpec extends ReposeValveTest {
    private static final List<String> EXISTING_HEADERS = [
        "1.1 ab.www.examplesite1.com, 1.1 ab.www.examplesite2.com",
        "1.1 potato.net(fancy) (FancyPotato)",
        "1.0 fred, 1.1 example.com (Apache/1.1)",
        "1.0 ricky, 1.1 ethel, 1.1 fred, 1.0 lucy",
        "1.0 api.example.xyz (Apache-Wolf/10.3)",
        "1.1 proxy63 (NetCache NetApp/1.2.345)",
        "1.1 1234567890a18392e8917f31example.frog.net (FrogsEverywhere)",
        "1.1 potato.cloud.dev.dfw1.derp.rackspace.com:123456 (Repose/8.5.0.0)",
        "1.0 Repose (Repose/7.3.5.0)",
        "1.1 Repose (Repose/7.1.3.2-SNAPSHOT)",
        "1.1 10.10.10.123:8080 (Repose/7.3.0.0)",
        "0.9 localhost:8080 (Repose/7.3.0.0)",
        "HTTP/1.1 LEGIT",
        "HTTP/2.0 pseudonym",
        $/HTTP/2.0 pseudonym (this, \(is\), a, comment)/$,
        "HTTP/2.0 pseudonym (yo (dawg (I heard (you (like) comments))))",
        "SIP/2.0/UDP 10.10.10.123:5060; branch=1234567890abc",
        "1.1 [2001:db8::1]:8080"
    ]

    @Shared CustomizableSocketServerConnector origin
    @Shared String requestPrefix
    @Shared String responsePrefix

    protected abstract Map viaSettings()

    def setupSpec() {
        deproxy = new Deproxy()
        Endpoint service = deproxy.addEndpoint(name: 'origin service', connectorFactory: { Endpoint endpoint ->
            new CustomizableSocketServerConnector(endpoint, properties.targetPort)
        })
        origin = service.serverConnector as CustomizableSocketServerConnector

        def settings = viaSettings()
        requestPrefix = settings.viaRequestPrefix ?: "localhost:$properties.reposePort"
        responsePrefix = settings.viaResponsePrefix ?: 'Repose'
        def params = properties.defaultTemplateParams + settings
        repose.configurationProvider.applyConfigs('common', params)
        repose.configurationProvider.applyConfigs('features/core/via', params)
        if (settings) {
            repose.configurationProvider.applyConfigs('features/core/via/element', params)
        }
        repose.start()
        repose.waitForNon500FromUrl(reposeEndpoint)
    }

    private String via(String protocol, String prefix) {
        return "$protocol $prefix (Repose/$properties.reposeVersion)"
    }

    def "both Via fields use the client version for #clientVersion requests and #originVersion responses"() {
        given:
        origin.httpProtocol = originVersion
        def chain = new MessageChain()
        String id = UUID.randomUUID().toString()
        def request = new HttpGet(reposeEndpoint)
        request.protocolVersion = clientVersion
        request.addHeader(REQUEST_ID_HEADER_NAME, id)
        def client = HttpClients.createDefault()
        deproxy.addMessageChain(id, chain)

        when:
        def response = client.execute(request)

        then:
        response.statusLine.statusCode == SC_OK
        chain.handlings.size() == 1
        chain.handlings.first().request.headers.findAll(VIA) == [via(protocol, requestPrefix)]
        // The current compatibility policy uses the request protocol in both directions.
        // RFC 7230 section 5.7.1 would use the origin protocol for the response.
        response.getHeaders(VIA)*.value == [via(protocol, responsePrefix)]

        cleanup:
        response?.close()
        client.close()
        deproxy.removeMessageChain(id)

        where:
        clientVersion        | originVersion || protocol
        HttpVersion.HTTP_1_0 | HTTP_1_0      || '1.0'
        HttpVersion.HTTP_1_0 | HTTP_1_1      || '1.0'
        HttpVersion.HTTP_1_1 | HTTP_1_0      || '1.1'
        HttpVersion.HTTP_1_1 | HTTP_1_1      || '1.1'
    }

    def "append to an existing request Via field without changing its value or order"() {
        given:
        origin.httpProtocol = HTTP_1_1

        when:
        def chain = deproxy.makeRequest(url: reposeEndpoint, headers: [(VIA): existing])

        then:
        chain.receivedResponse.code.toInteger() == SC_OK
        chain.handlings.size() == 1
        chain.handlings.first().request.headers.findAll(VIA).join(', ') == existing + ', ' + via('1.1', requestPrefix)

        where:
        existing << EXISTING_HEADERS
    }

    def "append to an existing response Via field without changing its value or order"() {
        given:
        origin.httpProtocol = HTTP_1_1

        when:
        def chain = deproxy.makeRequest(url: reposeEndpoint, defaultHandler: {
            new Response(SC_OK, null, [(VIA): existing])
        })

        then:
        chain.receivedResponse.code.toInteger() == SC_OK
        chain.handlings.size() == 1
        chain.receivedResponse.headers.findAll(VIA).join(', ') == existing + ', ' + via('1.1', responsePrefix)

        where:
        existing << EXISTING_HEADERS
    }
}
