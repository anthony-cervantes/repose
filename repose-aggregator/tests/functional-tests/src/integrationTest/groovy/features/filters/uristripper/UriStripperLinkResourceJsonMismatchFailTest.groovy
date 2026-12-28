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
import org.rackspace.deproxy.Response

import jakarta.servlet.http.HttpServletResponse

@Tag("scaffold.category.Filters")
class UriStripperLinkResourceJsonMismatchFailTest extends UriStripperJsonSpec {
    def setupSpec() {
        startUriStripper('linkresource/json/mismatchfail')
    }

    def "when configured to fail on mismatch, Repose returns a 500 if the response body link can't be updated due to no recognizable tokens"() {
        given: "the link in the JSON response doesn't contain the previous nor following token and the alt-link is legit"
        def requestUrl = "/foo/$tenantId/bar"
        jsonBuilder {
            link "/a/b/c/d/e/f/g/h"
            "alt-link" "/a/b/c/d/e/f/g/h"
            "other-field" "some value"
        }
        def responseHandler = { request -> new Response(200, null, jsonHeaders, jsonBuilder.toString()) }

        when: "a request is made"
        def mc = deproxy.makeRequest(url: reposeEndpoint + requestUrl, defaultHandler: responseHandler)

        then: "the response code is 500"
        mc.receivedResponse.code as Integer == HttpServletResponse.SC_INTERNAL_SERVER_ERROR
    }

    def "when configured to fail on mismatch, Repose returns a 500 if the token index is too high for the link"() {
        given: "the alt-link in the JSON response doesn't contain enough tokens and the link is legit"
        def requestUrl = "/foo/$tenantId/bar"
        jsonBuilder {
            link "/foo/bar"
            "alt-link" "/a/b/c"
            "other-field" "some value"
        }
        def responseHandler = { request -> new Response(200, null, jsonHeaders, jsonBuilder.toString()) }

        when: "a request is made"
        def mc = deproxy.makeRequest(url: reposeEndpoint + requestUrl, defaultHandler: responseHandler)

        then: "the response code is 500"
        mc.receivedResponse.code as Integer == HttpServletResponse.SC_INTERNAL_SERVER_ERROR
    }

    def "when configured to fail on mismatch, Repose returns a 500 if the JSON path to the link does not resolve"() {
        given: "the JSON response doesn't contain the link field at all"
        def requestUrl = "/foo/$tenantId/bar"
        jsonBuilder {
            "not-the-link" "/foo/bar"
        }
        def responseHandler = { request -> new Response(200, null, jsonHeaders, jsonBuilder.toString()) }

        when: "a request is made"
        def mc = deproxy.makeRequest(url: reposeEndpoint + requestUrl, defaultHandler: responseHandler)

        then: "the response code is 500"
        mc.receivedResponse.code as Integer == HttpServletResponse.SC_INTERNAL_SERVER_ERROR
    }
}
