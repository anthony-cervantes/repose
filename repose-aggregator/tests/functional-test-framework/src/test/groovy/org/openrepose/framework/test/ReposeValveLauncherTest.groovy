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

import javax.management.InstanceNotFoundException
import javax.management.MBeanServerConnection
import javax.management.MBeanServerFactory
import javax.management.ObjectName
import javax.management.StandardMBean

class ReposeValveLauncherTest extends Specification {
    private final ObjectName bean = new ObjectName(
        'repose:001="org",002="openrepose",003="core",004="services",005="jmx",006="ConfigurationInformation"')

    interface ReadinessMBean {
        boolean isNodeReady(String nodeId)
    }

    def "startup can probe before the bean registers and then check the requested node"() {
        given:
        def server = MBeanServerFactory.newMBeanServer()

        expect:
        !ReposeValveLauncher.isReposeNodeUp(server, 'node')

        when:
        def readiness = { String id -> id == 'node' } as ReadinessMBean
        server.registerMBean(new StandardMBean(readiness, ReadinessMBean), bean)

        then:
        !ReposeValveLauncher.isReposeNodeUp(server, 'other')
        ReposeValveLauncher.isReposeNodeUp(server, 'node')
    }

    def "a bean removed between lookup and invocation is not ready"() {
        given:
        int probes = 0
        def server = [
            queryNames: { pattern, query -> Set.of(bean) },
            invoke: { name, operation, arguments, signature ->
                probes++
                throw new InstanceNotFoundException()
            }
        ] as MBeanServerConnection

        expect:
        !ReposeValveLauncher.isReposeNodeUp(server, 'node')
        probes == 1
    }
}
