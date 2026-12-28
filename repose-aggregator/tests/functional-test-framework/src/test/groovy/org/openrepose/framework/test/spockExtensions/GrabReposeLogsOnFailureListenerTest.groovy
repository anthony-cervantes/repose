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
package org.openrepose.framework.test.spockExtensions

import org.openrepose.framework.test.TestProperties
import spock.lang.Specification
import spock.lang.TempDir

import static org.openrepose.framework.test.spockExtensions.GrabReposeLogsOnFailureListener.tail

class GrabReposeLogsOnFailureListenerTest extends Specification {
    @TempDir File directory

    def "log lookup uses the same file as the running suite"() {
        expect:
        TestProperties.logFileFor('features/example') == new TestProperties('features/example').logFile
    }

    def "include a small UTF-8 log intact and leave it on disk"() {
        given:
        def log = new File(directory, 'repose.log')
        def text = 'first line\nsecond line — café\n'
        log.setText(text, 'UTF-8')

        expect:
        tail(log) == text
        log.getText('UTF-8') == text
    }

    def "keep only recent complete lines from a large log"() {
        given:
        def log = new File(directory, 'repose.log')
        log.text = 'start' * 20000 + '\ncurrent request\nlast error\n'
        def size = log.length()

        expect:
        tail(log) == 'current request\nlast error\n'
        log.length() == size
    }

    def "cap a single giant line and release the file handle"() {
        given:
        def log = new File(directory, 'repose.log')
        log.text = 'X' * 50000

        expect:
        tail(log) == 'X' * (16 * 1024)
        log.delete()
    }
}
