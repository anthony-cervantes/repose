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
package features.core.proxy

import static org.springframework.http.HttpHeaders.*
import static org.springframework.http.MediaType.TEXT_PLAIN_VALUE

abstract class ChunkedProxySpec extends ProxySpec {
    private static final String TEST_BODY = 'Test body string'
    private static final List<String> BODY_METHODS = ['POST', 'PUT', 'DELETE', 'PATCH']
    private static final List<String> NO_BODY_METHODS = ['GET', 'HEAD', 'OPTIONS', 'TRACE']

    protected abstract String getChunkedMode()

    @Override
    protected String getProxyOverride() { 'chunked' + chunkedMode }

    def "#method with body [#body] and client chunking #chunked"() {
        given:
        def headers = [(CONTENT_TYPE): TEXT_PLAIN_VALUE]
        // Deproxy omits the encoding header for empty strings unless explicitly requested.
        if (body != null && chunked) headers[TRANSFER_ENCODING] = 'chunked'
        def forwardsBody = BODY_METHODS.contains(method) && body
        def encoded = forwardsBody && (chunkedMode == 'auto' ? chunked : chunkedMode == 'true')
        def hasLength = forwardsBody && !encoded

        when:
        def chain = deproxy.makeRequest(url: reposeEndpoint, method: method, headers: headers,
            requestBody: body, chunked: chunked)

        then:
        chain.sentRequest.headers.contains(TRANSFER_ENCODING) == (body != null && chunked)
        chain.sentRequest.headers.contains(CONTENT_LENGTH) == (body && !chunked)
        chain.sentRequest.body == (body ?: '')

        and:
        chain.handlings.size() == 1
        def origin = chain.handlings.first().request
        origin.headers.contains(CONTENT_TYPE)
        origin.headers.contains(TRANSFER_ENCODING) == encoded
        (origin.headers[TRANSFER_ENCODING]?.equalsIgnoreCase('chunked') as boolean) == encoded
        origin.headers.contains(CONTENT_LENGTH) == hasLength
        origin.headers[CONTENT_LENGTH] == (hasLength ? TEST_BODY.length().toString() : null)
        new String(origin.body) == (forwardsBody ? body : '')

        where:
        [method, body, chunked] << [BODY_METHODS + NO_BODY_METHODS, [TEST_BODY, '', null], [true, false]].combinations()
    }
}
