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
import org.rackspace.deproxy.Deproxy
import org.rackspace.deproxy.Response
import spock.lang.Unroll

@Tag("scaffold.category.Filters")
class CompressionTranslationTest extends CompressionRequestSpec {
    private static final String xmlResponseWithExtEntities = "<?xml version=\"1.0\" standalone=\"no\" ?> <!DOCTYPE a [  <!ENTITY license_agreement SYSTEM \"http://www.mydomain.com/license.xml\"> ]>  <a><remove-me>test</remove-me>&quot;somebody&license_agreement;</a>"
    private static final String xmlResponseWithXmlBomb = "<?xml version=\"1.0\"?> <!DOCTYPE lolz [   <!ENTITY lol \"lol\">   <!ENTITY lol2 \"&lol;&lol;&lol;&lol;&lol;&lol;&lol;&lol;&lol;&lol;\">   <!ENTITY lol3 \"&lol2;&lol2;&lol2;&lol2;&lol2;&lol2;&lol2;&lol2;&lol2;&lol2;\">   <!ENTITY lol4 \"&lol3;&lol3;&lol3;&lol3;&lol3;&lol3;&lol3;&lol3;&lol3;&lol3;\">   <!ENTITY lol5 \"&lol4;&lol4;&lol4;&lol4;&lol4;&lol4;&lol4;&lol4;&lol4;&lol4;\">   <!ENTITY lol6 \"&lol5;&lol5;&lol5;&lol5;&lol5;&lol5;&lol5;&lol5;&lol5;&lol5;\">   <!ENTITY lol7 \"&lol6;&lol6;&lol6;&lol6;&lol6;&lol6;&lol6;&lol6;&lol6;&lol6;\">   <!ENTITY lol8 \"&lol7;&lol7;&lol7;&lol7;&lol7;&lol7;&lol7;&lol7;&lol7;&lol7;\">   <!ENTITY lol9 \"&lol8;&lol8;&lol8;&lol8;&lol8;&lol8;&lol8;&lol8;&lol8;&lol8;\"> ]> <lolz>&lol9;</lolz>"
    def setupSpec() {
        def params = properties.defaultTemplateParams
        repose.configurationProvider.applyConfigs("common", params)
        repose.configurationProvider.applyConfigs("features/filters/compression/translation", params)
        repose.start()
        deproxy = new Deproxy()
        deproxy.addEndpoint(properties.targetPort)
    }

    @Unroll("Requesting with XML Entities: #reqBody")
    def "when translating request"() {

        when: "User sends requests through repose"
        def resp = deproxy.makeRequest(
                url: (String) reposeEndpoint,
                method: "GET",
                headers: ['content-type': 'application/xml', 'accept': 'application/xml'],
                requestBody: reqBody)

        then: "Response code should contain"
        resp.receivedResponse.code == "400"

        where:
        reqBody << [
                xmlResponseWithXmlBomb,
                xmlResponseWithExtEntities
        ]

    }

    @Unroll
    def "origin error bodies are compressed with #encoding"() {
        when:
        def chain = deproxy.makeRequest(url: reposeEndpoint, headers: ['Accept-Encoding': encoding],
            defaultHandler: { new Response(500, 'Server Error', [:], CONTENT) })

        then:
        chain.handlings.size() == 1
        chain.receivedResponse.code == '500'
        chain.receivedResponse.headers.getFirstValue('Content-Encoding') == encoding
        !chain.receivedResponse.headers.contains('Accept-Encoding')
        // Deproxy decodes the response using Content-Encoding.
        text(chain.receivedResponse.body) == CONTENT

        where:
        encoding << ['gzip', 'x-gzip', 'deflate']
    }

    @Unroll
    def "skip #encoding compression for #reason"() {
        when:
        def chain = deproxy.makeRequest(url: reposeEndpoint,
            headers: ['Accept-Encoding': encoding] + requestHeaders,
            defaultHandler: { new Response(200, 'OK', responseHeaders, body) })

        then:
        chain.handlings.size() == 1
        chain.receivedResponse.code == '200'
        !chain.receivedResponse.headers.contains('Content-Encoding')
        !chain.receivedResponse.headers.contains('Accept-Encoding')
        text(chain.handlings[0].response.body) == body
        text(chain.receivedResponse.body) == body

        where:
        reason                  | requestHeaders         | responseHeaders                      | body
        'small bodies'          | [:]                    | [:]                                  | 'nocompress'
        'an excluded agent'     | ['User-Agent': 'test'] | ['User-Agent': 'test']               | CONTENT
        'excluded content type' | [:]                    | ['Content-Type': 'application/form'] | CONTENT
        combined:
        encoding << ['gzip', 'x-gzip', 'deflate', 'identity']
    }
}
