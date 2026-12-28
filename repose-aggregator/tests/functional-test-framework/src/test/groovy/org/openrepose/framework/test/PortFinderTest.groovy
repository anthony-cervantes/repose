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

import java.nio.file.Path

class PortFinderTest extends Specification {
    @TempDir
    Path root

    def "workers cannot hand out the same port while services are still starting"() {
        given:
        def first = new PortFinder(root, 10000, 65535, 100)
        def second = new PortFinder(root, 10000, 65535, 100)

        when:
        def ports = (1..240).collectMany { [first.nextOpenPort, second.nextOpenPort] }

        then:
        ports.toSet().size() == 480
        ports.every { it in 10000..65535 }

        cleanup:
        first.close()
        second.close()
    }

    def "a worker releases its last partial block on close"() {
        given:
        def first = new PortFinder(root, 10000, 10099, 200)
        def second = new PortFinder(root, 10000, 10099, 200)
        int port = first.nextOpenPort

        when:
        second.nextOpenPort

        then:
        thrown(SocketException)

        when:
        first.close()
        def next = new PortFinder(root, 10000, 10099, 200)

        then:
        next.nextOpenPort == port

        cleanup:
        first.close()
        second.close()
        next?.close()
    }

    def "exhausting a range of busy ports terminates"() {
        given:
        def listener = new ServerSocket(0)
        def finder = new PortFinder(root, listener.localPort, listener.localPort, 1)

        when:
        finder.nextOpenPort

        then:
        thrown(SocketException)

        cleanup:
        finder.close()
        listener.close()
    }

    def "reject invalid port settings before scanning"() {
        when:
        new PortFinder(root, start, max, blockSize)

        then:
        thrown(IllegalArgumentException)

        where:
        start | max   | blockSize
        0     | 65535 | 100
        10000 | 65536 | 100
        10000 | 9999  | 100
        10000 | 65535 | 0
        10000 | 65535 | 65536
    }
}
