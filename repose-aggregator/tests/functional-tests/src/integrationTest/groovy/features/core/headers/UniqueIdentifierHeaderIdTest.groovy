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

import org.rackspace.deproxy.MessageChain
import org.rackspace.deproxy.Response
import spock.lang.Tag
import spock.lang.Unroll

@Tag("scaffold.category.Core")
class UniqueIdentifierHeaderIdTest extends HeaderHandlingSpec {
    @Unroll("Request: #method")
    def "Repose will add the tracing header if not present"() {
        setup:
        def headers = [
                'Content-Length': '0',
                'Content-type'  : "application/xml",
                'Accept'        : "application/xml"
        ]
        when: "When make request along with other headers"

        MessageChain mc = deproxy.makeRequest(url: reposeEndpoint, headers: headers)

        then:
        mc.handlings.size() == 1
        mc.handlings[0].request.headers.contains("Accept")
        mc.handlings[0].request.headers.contains("x-trans-id")

        where:
        method << ["GET", "POST"]
    }

    @Unroll("Request: #method already have unique id")
    def "Don't need to add the tracing header if comming request already have one"() {
        setup:
        def randomid = UUID.randomUUID().toString()
        def headers = [
                'Content-Length': '0',
                'Content-type'  : "application/xml",
                'Accept'        : "application/xml",
                'x-trans-id'    : randomid
        ]
        when: "When make request along with other headers"

        MessageChain mc = deproxy.makeRequest(url: reposeEndpoint, headers: headers)

        then:
        mc.handlings.size() == 1
        mc.handlings[0].request.headers.contains("Accept")
        mc.handlings[0].request.headers.contains("x-trans-id")
        mc.handlings[0].request.headers.getFirstValue("x-trans-id") == randomid

        where:
        method << ["GET", "POST"]
    }

    def "Origin service http should include trace header id"() {
        setup:
        def headers = [
                'Content-Length': '0',
                'Content-type'  : "application/xml",
        ]

        when: "Set default handler from origin"
        MessageChain mc = deproxy.makeRequest(url: reposeEndpoint, defaultHandler: { new Response(200, null, headers) })

        then:
        mc.handlings.size() == 1
        mc.receivedResponse.headers.contains("Content-Length")
        mc.receivedResponse.headers.contains("Content-type")
        mc.receivedResponse.headers.contains("x-trans-id")
    }

    @Unroll("Failed response with status code #respcode")
    def "Failed response from repose also include tracing header"() {
        setup:
        def headers = [
                'Content-Length': '0',
                'Content-type'  : "application/xml",
        ]

        when: "Set default handler from origin"
        MessageChain mc = deproxy.makeRequest(url: reposeEndpoint, defaultHandler: { new Response(respcode, body, headers) })
        def requestid = mc.handlings[0].request.headers.getFirstValue("x-trans-id")

        then:
        mc.receivedResponse.headers.contains("Content-Length")
        mc.receivedResponse.headers.contains("Content-type")
        mc.receivedResponse.headers.contains("x-trans-id")
        mc.receivedResponse.headers.getFirstValue("x-trans-id") == requestid

        where:
        respcode | body
        "413"    | "Request Entity Too Large"
        "400"    | "Bad Request"
        "401"    | "Unauthorized"
        "500"    | "Server Error"
        "502"    | "Bad Gateway"

    }
}
