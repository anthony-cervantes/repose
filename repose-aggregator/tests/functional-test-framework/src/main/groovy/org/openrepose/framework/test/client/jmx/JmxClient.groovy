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
package org.openrepose.framework.test.client.jmx

import org.spockframework.runtime.SpockAssertionError
import org.spockframework.runtime.SpockTimeoutError
import spock.util.concurrent.PollingConditions

import javax.management.MBeanServerConnection
import javax.management.ObjectInstance
import javax.management.ObjectName
import javax.management.remote.JMXConnector
import javax.management.remote.JMXConnectorFactory
import javax.management.remote.JMXServiceURL

class JmxClient implements Closeable {
    private static final String COUNT_ATTRIBUTE = 'Count'
    private final JMXConnector connector
    final MBeanServerConnection server

    JmxClient(String jmxUrl) {
        connector = JMXConnectorFactory.connect(new JMXServiceURL(jmxUrl))
        server = connector.MBeanServerConnection
    }

    @Override
    void close() {
        connector.close()
    }

    private static void eventually(Closure assertion) {
        new PollingConditions(timeout: 25, delay: 0.5).eventually(assertion)
    }

    int getMBeanCountAttribute(String name) {
        try {
            server.getAttribute(new ObjectName(name), COUNT_ATTRIBUTE) as int
        } catch (Exception ignored) {
            0
        }
    }

    int getMBeanCountAttributeWithWaitForNonZero(String name) {
        getMBeanAttribute(name, COUNT_ATTRIBUTE) as int
    }

    def getMBeanAttribute(name, attr) {
        def value
        eventually {
            value = server.getAttribute(new ObjectName(name), attr)
            assert value != null
        }
        value
    }

    // Some tests sample MBeans during a configuration reload, without waiting.
    Collection<ObjectInstance> quickMBeans(domain, expectedClassName) {
        try {
            beansOfType(domain, expectedClassName)
        } catch (Exception ignored) {
            []
        }
    }

    private Collection<ObjectInstance> beansOfType(domain, expectedClassName) {
        server.queryMBeans(new ObjectName(domain), null).findAll { it.className == expectedClassName }
    }

    Collection<ObjectInstance> getMBeans(domain, expectedClassName, expectedCount) {
        def beans
        eventually {
            beans = beansOfType(domain, expectedClassName)
            assert beans.size() == expectedCount
        }
        beans
    }

    Collection<ObjectInstance> getMBeans(domain) {
        def beans
        eventually {
            beans = server.queryMBeans(new ObjectName(domain), null)
            assert beans
        }
        beans
    }

    def getMBeanNames(domain) {
        def beans
        try {
            eventually {
                beans = server.queryNames(new ObjectName(domain), null)
                assert beans
            }
        } catch (SpockTimeoutError failure) {
            def names = server.queryNames(null, null)*.canonicalName
            throw new SpockAssertionError("Unable to find MBeans for ${domain}. Available beans: ${names}", failure)
        }
        beans
    }
}
