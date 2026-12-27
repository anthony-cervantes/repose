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
import spock.lang.TempDir

import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

class ReposeLogSearchTest extends Specification {
    @TempDir File directory

    def "a wait reads all matching lines even if the server creates the log after startup"() {
        given:
        def log = new File(directory, 'server.log')
        def search = new ReposeLogSearch(log.path)
        def writer = Thread.start {
            Thread.sleep(100)
            log.text = 'ready 1\nbooting\nready 2\n'
        }

        expect:
        search.awaitByString('ready [0-9]', 2, 5) == ['ready 1', 'ready 2']
        search.searchByString('booting') == ['booting']

        cleanup:
        writer.join()
    }

    def "clients can switch the log location between searches"() {
        given:
        def first = new File(directory, 'first.log')
        def next = new File(directory, 'next.log')
        first.text = 'ready 1'
        next.text = 'ready 2'
        def search = new ReposeLogSearch(first.path)

        expect:
        search.searchByString('ready') == ['ready 1']

        when:
        search.setLogFileLocation(next.path)

        then:
        search.searchByString('ready') == ['ready 2']
    }

    def "waiting for missing lines times out and cleaning keeps the log file"() {
        given:
        def log = new File(directory, 'server.log')
        def search = new ReposeLogSearch(log.path)
        log.text = 'started'

        when:
        search.awaitByString('started', 2, 10, TimeUnit.MILLISECONDS)

        then:
        thrown(TimeoutException)

        when:
        search.cleanLog()

        then:
        log.isFile()
        log.text.empty
    }
}
