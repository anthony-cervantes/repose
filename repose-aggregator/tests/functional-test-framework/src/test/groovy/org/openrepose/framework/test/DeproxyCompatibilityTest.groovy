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
package org.openrepose.framework.test

import com.sun.net.httpserver.HttpServer
import org.rackspace.deproxy.Deproxy
import spock.lang.Specification

class DeproxyCompatibilityTest extends Specification {
    def "the legacy Deproxy client can send a request with the framework's Groovy runtime"() {
        given:
        def server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/probe") { exchange ->
            exchange.responseHeaders.add("X-Probe", exchange.requestMethod)
            exchange.sendResponseHeaders(204, -1)
            exchange.close()
        }
        server.start()
        def client = new Deproxy()

        when:
        def chain = client.makeRequest(url: "http://127.0.0.1:${server.address.port}/probe", method: "GET")

        then:
        chain.receivedResponse.code == "204"
        chain.receivedResponse.headers.getFirstValue("X-Probe") == "GET"

        cleanup:
        client?.shutdown()
        server?.stop(0)
    }
}
