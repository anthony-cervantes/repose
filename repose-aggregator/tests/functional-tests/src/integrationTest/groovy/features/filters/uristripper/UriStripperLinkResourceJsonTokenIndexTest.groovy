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
import spock.lang.Unroll

@Tag("scaffold.category.Filters")
class UriStripperLinkResourceJsonTokenIndexTest extends UriStripperJsonSpec {
    def setupSpec() {
        startUriStripper('linkresource/json/tokenindex')
    }

    @Unroll
    def "when configured to update the token-index #index, the JSON response body link should be updated from #responseBodyLink to #modifiedResponseBodyLink"() {
        given: "the JSON response body has the configured link"
        def requestUrl = "/foo/$tenantId/bar"
        jsonBuilder {
            "$jsonPath" responseBodyLink
        }
        def responseHandler = { request -> new Response(200, null, jsonHeaders, jsonBuilder.toString()) }

        when: "a request is made and the JSON response body is parsed"
        def mc = deproxy.makeRequest(url: reposeEndpoint + requestUrl, defaultHandler: responseHandler)
        def responseJson = jsonSlurper.parseText(mc.receivedResponse.body as String)

        then: "the response body link is modified"
        responseJson."$jsonPath" == modifiedResponseBodyLink

        where:
        jsonPath | index | responseBodyLink   | modifiedResponseBodyLink
        "link-a" | 0     | "/"                | "/$tenantId"
        "link-a" | 0     | "/a/b/c/d/e/f/g/h" | "/$tenantId/a/b/c/d/e/f/g/h"
        "link-b" | 1     | "/a/b/c/d/e/f/g/h" | "/a/$tenantId/b/c/d/e/f/g/h"
        "link-c" | 5     | "/a/b/c/d/e/f/g/h" | "/a/b/c/d/e/$tenantId/f/g/h"
        "link-c" | 5     | "/a/b/c/d/e"       | "/a/b/c/d/e/$tenantId"
        "link-c" | 5     | "/a/b/c"           | "/a/b/c"
    }

    def "when a JSON response body contains multiple link-resources, they are all updated"() {
        given: "the JSON response body contains multiple link-resources"
        def requestUrl = "/foo/$tenantId/bar"
        def responseBodyLink = "/a/b/c/d/e/f/g/h"
        jsonBuilder {
            "link-a" responseBodyLink
            "link-b" responseBodyLink
            "link-c" responseBodyLink
        }
        def responseHandler = { request -> new Response(200, null, jsonHeaders, jsonBuilder.toString()) }

        when: "a request is made and the JSON response body is parsed"
        def mc = deproxy.makeRequest(url: reposeEndpoint + requestUrl, defaultHandler: responseHandler)
        def responseJson = jsonSlurper.parseText(mc.receivedResponse.body as String)

        then: "all of the links in the response body are updated correctly"
        responseJson."link-a" == "/$tenantId/a/b/c/d/e/f/g/h"
        responseJson."link-b" == "/a/$tenantId/b/c/d/e/f/g/h"
        responseJson."link-c" == "/a/b/c/d/e/$tenantId/f/g/h"
    }

    def "when a complicated JSON path is configured, it should work fine"() {
        given: "the JSON response body contains the complicated JSON path link"
        def requestUrl = "/foo/$tenantId/bar"
        def responseBodyLink = "/foo/bar"
        jsonBuilder.foo {
            bar {
                baz {
                    link responseBodyLink
                }
            }
        }
        def responseHandler = { request -> new Response(200, null, jsonHeaders, jsonBuilder.toString()) }

        when: "a request is made and the JSON response body is parsed"
        def mc = deproxy.makeRequest(url: reposeEndpoint + requestUrl, defaultHandler: responseHandler)
        def responseJson = jsonSlurper.parseText(mc.receivedResponse.body as String)

        then: "the response body link is modified"
        responseJson.foo.bar.baz.link == requestUrl
    }
}
