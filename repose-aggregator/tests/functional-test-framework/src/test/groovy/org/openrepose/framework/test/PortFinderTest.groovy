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

class PortFinderTest extends Specification {
    def "a worker starting near the last port can allocate a full set of distinct ports"() {
        given:
        // 7775 steps of 100 place this worker at port 65532.
        def finder = new PortFinder(workerOffset: 7775L * 100)

        when:
        def ports = (1..12).collect { finder.nextOpenPort }

        then:
        ports.toSet().size() == 12
        ports.every { it in finder.startPort..finder.maxPort }
        ports.last() < 65532
    }

    def "exhausting a range of busy ports terminates"() {
        given:
        def listener = new ServerSocket(0)
        def finder = new PortFinder(startPort: listener.localPort, maxPort: listener.localPort)

        when:
        finder.nextOpenPort

        then:
        thrown(SocketException)

        cleanup:
        listener.close()
    }
}
