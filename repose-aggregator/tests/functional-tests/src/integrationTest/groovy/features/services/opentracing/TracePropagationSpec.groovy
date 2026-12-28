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
package features.services.opentracing

abstract class TracePropagationSpec extends OpenTracingSpec {
    protected String trace(String method, Map headers = [:]) {
        def chain = send(method, headers)
        def span = getSpan(chain.handlings.first().request)
        if (identity) {
            assert !chain.orphanedHandlings.empty
            chain.orphanedHandlings.each {
                def child = getSpan(it.request)
                assert child != headers[HEADER]
                assert reposeLogSearch.awaitByString(spanLog(child)).size() == 1
            }
        }
        span
    }

    def "replace an invalid parent #parent on #method"() {
        expect:
        trace(method, [(HEADER): parent]) != parent

        where:
        method << METHODS
        combined:
        parent << INVALID
    }

    def "preserve the trace ID of parent #parent on #method"() {
        when:
        def child = decodeSpan(trace(method, [(HEADER): parent])).split(':')
        def incoming = decodeSpan(parent).split(':')

        then:
        child.size() == 4
        child[0] == incoming[0]
        child[1] != incoming[1]

        where:
        method << METHODS
        combined:
        parent << VALID
    }
}
