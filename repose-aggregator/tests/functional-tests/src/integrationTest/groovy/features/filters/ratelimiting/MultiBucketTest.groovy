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
package features.filters.ratelimiting

import org.openrepose.framework.test.ReposeValveTest
import org.rackspace.deproxy.Deproxy
import spock.lang.Tag

import static java.util.concurrent.TimeUnit.MINUTES

@Tag("scaffold.category.Filters")
class MultiBucketTest extends ReposeValveTest {
    def setupSpec() {
        deproxy = new Deproxy()
        deproxy.addEndpoint(properties.targetPort)
        def params = properties.defaultTemplateParams
        repose.configurationProvider.applyConfigs('common', params)
        repose.configurationProvider.applyConfigs('features/filters/ratelimiting/multibucket', params)
        repose.start()
        repose.waitForNon500FromUrl(reposeEndpoint)
    }

    private static Map newUser(String group) {
        ['X-PP-User': UUID.randomUUID().toString(), 'X-PP-Groups': group]
    }

    private String status(Map headers, String path, String method = 'GET') {
        deproxy.makeRequest(method: method, url: reposeEndpoint + path, headers: headers).receivedResponse.code
    }

    private void exhaust(Map headers, String path, int allowed, String method = 'GET') {
        allowed.times {
            assert status(headers, path, method) == '200'
        }
        assert status(headers, path, method) == '413'
    }

    def "separate users get separate buckets"() {
        expect:
        exhaust(newUser('limitAll'), '/resource', 3)
        exhaust(newUser('limitAll'), '/resource', 3)
    }

    def "requests in the intersection of two limits decrement both counters"() {
        given:
        def user = newUser('overlappingLimits')

        expect:
        exhaust(user, '/resource', 3)
        status(user, '/resource', 'POST') == '413'
        status(user, '/item') == '413'
    }

    def "requests outside the intersection of #group count separately"() {
        given:
        def user = newUser(group)

        expect:
        exhaust(user, '/resource', 3, method)
        exhaust(user, '/item', 3)

        where:
        group               | method
        'overlappingLimits' | 'POST'
        'disjointLimits'    | 'GET'
    }

    def "exhausting the parent resource also blocks its subresource"() {
        given:
        def user = newUser('subsetLimitsByUri')

        expect:
        exhaust(user, '/resource', 4)
        status(user, '/resource/subresource') == '413'
    }

    def "the parent limit counts requests to the subresource"() {
        given:
        def user = newUser('subsetLimitsByUri')

        expect:
        exhaust(user, '/resource/subresource', 2)
        exhaust(user, '/resource', 1)
    }

    def "requests using #method exhaust the shared method limit"() {
        given:
        def user = newUser('subsetLimitsByMethod')

        expect:
        exhaust(user, '/resource', 3, method)
        others.each { assert status(user, '/resource', it) == '413' }

        where:
        method | others
        'POST' | ['GET']
        'GET'  | ['POST', 'PUT', 'DELETE']
    }

    def "short and long windows on the same resource maintain separate counters"() {
        given:
        def user = newUser('differentUnits')

        expect:
        exhaust(user, '/resource', 3)
        sleep(2000)
        exhaust(user, '/resource', 2)
        sleep(2000)
        status(user, '/resource') == '413'
        status(user, '/resource') == '413'
    }

    def "a rejection by the first limit leaves later counters unchanged"() {
        given:
        def user = newUser('limitsInOrder')

        expect:
        exhaust(user, '/12', 2)
        exhaust(user, '/s2', 1)
    }

    def "the ALL bucket counts #scenario"() {
        given:
        def user = newUser('allMethods')

        expect:
        methods.each { assert status(user, '', it) == '200' }
        status(user, '') == '413'

        where:
        scenario            | methods
        'different methods' | ['GET', 'DELETE', 'POST', 'PUT', 'PATCH', 'HEAD', 'OPTIONS', 'TRACE']
        'repeated GETs'     | ['GET'] * 8
    }

    def "the methods named by a single limit share its bucket"() {
        given:
        def user = newUser('multipleMethods')

        expect:
        ['GET', 'POST', 'PUT'].each { assert status(user, '', it) == '200' }
        status(user, '') == '413'
    }

    def "methods outside the limit still work after the bucket is exhausted"() {
        given:
        def user = newUser('multipleMethods')

        expect:
        ['GET', 'POST', 'PUT'].each { assert status(user, '', it) == '200' }
        status(user, '') == '413'
        ['DELETE', 'PATCH', 'HEAD', 'OPTIONS', 'TRACE'].each { assert status(user, '', it) == '200' }
    }

    def "a burst of requests respects the configured rate limit"() {
        given:
        def user = newUser('multipleMethods')
        int limit = 3

        when:
        def results = (1..50).collect {
            def code = status(user, '')
            sleep(1000)
            code
        }

        then:
        results.every { it in ['200', '413'] }
        results.count('200') > 0
        results.count('200') < 2 * limit - 1
    }

    def "a fixed one-minute window starts with the first request"() {
        given:
        def user = newUser('fixedTimeWindow')
        assert status(user, '/resource') == '200'
        sleep(57000)

        when:
        long start = System.nanoTime()
        exhaust(user, '/resource', 2)
        sleep(4000)
        exhaust(user, '/resource', 3)

        then: "five requests passed within one minute, across the window boundary"
        System.nanoTime() - start < MINUTES.toNanos(1)
    }
}
