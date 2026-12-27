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
package features.filters.uristripper

import spock.lang.Tag

import jakarta.servlet.http.HttpServletResponse

@Tag("scaffold.category.Filters")
class UriStripperRequestLinkResourceJsonMismatchFailTest extends UriStripperJsonSpec {
    def setupSpec() {
        startUriStripper('linkresource/request/json/mismatchfail')
    }

    def "when configured to fail on mismatch, Repose returns a 500 if the token index is too high for the link"() {
        given: "the alt-link in the JSON request doesn't contain enough tokens and the link is legit"
        def requestUrl = "/foo/$tenantId/bar"
        jsonBuilder {
            link "/foo/bar"
            "alt-link" "/a/b/c"
            "other-field" "some value"
        }

        when: "a request is made"
        def mc = deproxy.makeRequest(url: reposeEndpoint + requestUrl,
                method: "POST",
                headers: jsonHeaders,
                requestBody: jsonBuilder.toString())

        then: "the response code is 500"
        mc.receivedResponse.code as Integer == HttpServletResponse.SC_BAD_REQUEST
    }

    def "when configured to fail on mismatch, Repose returns a 500 if the JSON path to the link does not resolve"() {
        given: "the JSON request doesn't contain the link field at all"
        def requestUrl = "/foo/$tenantId/bar"
        jsonBuilder {
            "not-the-link" "/foo/bar"
        }

        when: "a request is made"
        def mc = deproxy.makeRequest(url: reposeEndpoint + requestUrl,
                method: "POST",
                headers: jsonHeaders,
                requestBody: jsonBuilder.toString())

        then: "the response code is 500"
        mc.receivedResponse.code as Integer == HttpServletResponse.SC_BAD_REQUEST
    }
}
