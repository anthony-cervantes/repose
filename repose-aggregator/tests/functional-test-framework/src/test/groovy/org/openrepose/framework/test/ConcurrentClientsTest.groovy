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

import spock.lang.Specification

import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

class ConcurrentClientsTest extends Specification {
    def "returns results in client order when the clients overlap"() {
        given:
        def ready = new CountDownLatch(4)

        expect:
        ReposeValveTest.runClients(4) { index ->
            ready.countDown()
            assert ready.await(10, TimeUnit.SECONDS)
            index
        } == [0, 1, 2, 3]
    }

    def "propagates the worker failure itself"() {
        given:
        def problem = new IllegalStateException('failed request')

        when:
        ReposeValveTest.runClients(2) { index ->
            if (index == 1) throw problem
        }

        then:
        def failure = thrown(IllegalStateException)
        failure.is(problem)
    }

    def "cancels blocked requests at the deadline"() {
        given:
        def blocked = new CountDownLatch(1)

        when:
        ReposeValveTest.runClients(1, 1) { blocked.await() }

        then:
        thrown(TimeoutException)
    }
}
