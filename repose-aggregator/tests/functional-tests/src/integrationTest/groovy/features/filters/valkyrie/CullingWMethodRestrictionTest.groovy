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
package features.filters.valkyrie

import groovy.json.JsonSlurper
import spock.lang.Tag

@Tag("scaffold.category.Filters")
class CullingWMethodRestrictionTest extends ValkyrieCollectionSpec {
    def setupSpec() {
        startValkyrie('valkyrie', 'valkyrie/collectionresources', 'valkyrie/collectionresources/methodrestriction')
    }

    def "return #size resources for #method with access to #first and #second"() {
        when:
        def chain = requestResources(method, first, second)

        then:
        chain.receivedResponse.code == '200'
        chain.handlings.size() == 1
        def result = new JsonSlurper().parseText(chain.receivedResponse.body as String)
        result.values.size() == size
        result.metadata.count == size
        chain.receivedResponse.headers.contains('x-trans-id')
        chain.orphanedHandlings.every { it.request.headers.contains('x-trans-id') }

        where:
        method    | first    | second   | size
        'GET'     | '520707' | '511123' | 1
        'PATCH'   | '520708' | '511123' | 1
        'PUT'     | '520707' | '520708' | 2
        'GET'     | '520705' | '520706' | 0
        'POST'    | '520707' | '511123' | 2
        'DELETE'  | '520707' | '511123' | 2
        'OPTIONS' | '520707' | '511123' | 2
        'TRACE'   | '520707' | '520708' | 2
    }

    def "return an empty body for #method on a resource path"() {
        when:
        def chain = requestResources(method, first, second)

        then:
        chain.receivedResponse.code == status
        chain.handlings.size() == forwarded
        !chain.receivedResponse.body

        where:
        method    | first    | second   | status | forwarded
        'HEAD'    | '520708' | '511123' | '200'  | 1
        // CONNECT requires an authority target. Jetty rejects /resources before dispatch.
        'CONNECT' | '520707' | '520706' | '400'  | 0
    }

    def "reject a CONNECT tunnel to an authority without contacting the origin"() {
        when:
        String authority = "localhost:$properties.targetPort"
        def chain = deproxy.makeRequest(url: reposeEndpoint, method: 'CONNECT', path: authority, headers: [Host: authority])

        then:
        chain.receivedResponse.code == '405'
        chain.handlings.empty
    }
}
