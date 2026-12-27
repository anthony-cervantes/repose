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

import groovy.transform.PackageScope
import org.openrepose.commons.config.parser.jaxb.JaxbConfigurationParser
import org.openrepose.commons.config.resource.impl.BufferedURLConfigurationResource
import org.openrepose.core.systemmodel.config.SystemModel
import org.openrepose.framework.test.client.jmx.JmxClient

import javax.management.InstanceNotFoundException
import javax.management.MBeanServerConnection
import javax.management.ObjectName
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

import static org.linkedin.groovy.util.concurrent.GroovyConcurrentUtils.waitForCondition

class ReposeValveLauncher extends ReposeLauncher {

    boolean debugEnabled
    boolean doSuspend
    String reposeJar
    String configDir

    def reposeEndpoint
    int reposePort

    JmxClient jmx
    def jmxPort = null
    def debugPort = null
    private final Map<String, String> additionalEnvironment = [:]

    // Parallel Gradle workers may be running their own Repose instances.
    private static final Set<Process> CHILDREN = ConcurrentHashMap.newKeySet()
    private static final ObjectName CONFIGURATION_BEANS = new ObjectName(
        '*:001="org",002="openrepose",003="core",004="services",005="jmx",006="ConfigurationInformation"')

    static def DEFAULT_REPOSE_XMX = "1024M"
    static def DEFAULT_REPOSE_XMS = "512M"

    ReposeConfigurationProvider configurationProvider

    ReposeValveLauncher(ReposeConfigurationProvider configurationProvider,
                        TestProperties properties) {
        this(configurationProvider,
                properties.reposeJar,
                properties.reposeEndpoint,
                properties.configDirectory,
                properties.reposePort
        )
    }

    ReposeValveLauncher(ReposeConfigurationProvider configurationProvider,
                        String reposeJar,
                        String reposeEndpoint,
                        String configDir,
                        int reposePort) {
        this.configurationProvider = configurationProvider
        this.reposeJar = reposeJar
        this.reposeEndpoint = reposeEndpoint
        this.reposePort = reposePort
        this.configDir = configDir
    }

    @Override
    void start() {
        this.start([:])
    }

    void start(Map params) {

        start(params.getOrDefault('killOthersBeforeStarting', true),
              params.getOrDefault('waitOnJmxAfterStarting', true),
              params.getOrDefault('nodeId', ''),
              params.getOrDefault('reposeXmx', DEFAULT_REPOSE_XMX),
              params.getOrDefault('reposeXms', DEFAULT_REPOSE_XMS))
    }

    void start(boolean killOthersBeforeStarting, boolean waitOnJmxAfterStarting, String nodeId,
               String xmx = DEFAULT_REPOSE_XMX, String xms = DEFAULT_REPOSE_XMS) {
        if (!new File(reposeJar).isFile()) {
            throw new FileNotFoundException("Missing or invalid Repose Valve JAR: $reposeJar")
        }
        if (!new File(configDir).isDirectory()) {
            throw new FileNotFoundException("Missing or invalid configuration directory: $configDir")
        }

        if (killOthersBeforeStarting) {
            stop(5000, false)
            CHILDREN.each { child -> stopProcess(child, 5000, false) }
        }

        jmxPort = jmxPort ?: PortFinder.instance.getNextOpenPort()
        def command = [
            new File(System.getProperty('java.home'), 'bin/java').absolutePath,
            '-Djava.util.logging.manager=org.apache.logging.log4j.jul.LogManager',
            "-Xmx$xmx", "-Xms$xms", '-XX:+HeapDumpOnOutOfMemoryError',
            "-Dcom.sun.management.jmxremote.port=$jmxPort",
            '-Dcom.sun.management.jmxremote.host=127.0.0.1',
            '-Djava.rmi.server.hostname=127.0.0.1',
            '-Dcom.sun.management.jmxremote.authenticate=false',
            '-Dcom.sun.management.jmxremote.ssl=false',
            '-Dcom.sun.management.jmxremote.local.only=true'
        ]
        if (debugEnabled) {
            debugPort = debugPort ?: PortFinder.instance.getNextOpenPort()
            command << "-agentlib:jdwp=transport=dt_socket,address=$debugPort,server=y,suspend=${doSuspend ? 'y' : 'n'}"
            if (doSuspend) println("Connect the debugger to port $debugPort to continue")
        }

        def coverage = System.getProperty('jacocoArguments')
        if (coverage) command << coverage
        command.addAll(System.getProperty('javaArguments', '').tokenize())
        command.addAll(['-jar', reposeJar, '-c', configDir])

        def builder = new ProcessBuilder(command.collect { it.toString() })
        builder.environment().putAll(additionalEnvironment)
        Process child = builder.start()
        this.process = child
        CHILDREN.add(child)
        child.onExit().thenRun { CHILDREN.remove(child) }
        child.consumeProcessOutput(System.out, System.err)

        if (waitOnJmxAfterStarting) {
            def jmxUrl = "service:jmx:rmi:///jndi/rmi://127.0.0.1:${jmxPort}/jmxrmi"
            waitForCondition(clock, '60s', '1s') {
                connectViaJmxRemote(jmxUrl)
            }
            String expectedNode = nodeId ?: singleNodeId()
            print("Waiting for Repose node ${expectedNode} to start: ")
            waitForCondition(clock, "${MAX_STARTUP_TIME}s", '1s') {
                isReposeNodeUp(jmx.server, expectedNode)
            }
        }
    }

    def connectViaJmxRemote(jmxUrl) {
        try {
            jmx = new JmxClient(jmxUrl)
            return true
        } catch (Exception ex) {
            return false
        }
    }

    @Override
    void stop() {
        this.stop([:])
    }

    void stop(Map params) {
        stop(params.getOrDefault('timeout', 45000), params.getOrDefault('throwExceptionOnKill', true))
    }

    void stop(int timeout, boolean throwExceptionOnKill) {
        try {
            jmx?.close()
        } catch (IOException ignored) {
            // The child may already have exited.
        } finally {
            jmx = null
            stopProcess(process, timeout, throwExceptionOnKill)
        }
    }

    private static void stopProcess(Process child, int timeout, boolean throwExceptionOnKill) {
        if (!child?.alive) return
        // Signal through the handle so Process.destroy() does not close the
        // streams while Groovy is still reading the shutdown log.
        def handle = child.toHandle()
        handle.destroy()
        if (!child.waitFor(timeout, TimeUnit.MILLISECONDS)) {
            handle.destroyForcibly()
            if (!child.waitFor(5, TimeUnit.SECONDS) || throwExceptionOnKill) {
                throw new TimeoutException("Repose did not shut down within ${timeout}ms")
            }
        }
    }

    @Override
    void enableDebug() {
        this.debugEnabled = true
    }

    @Override
    void enableSuspend() {
        this.debugEnabled = true
        this.doSuspend = true
    }

    void addToEnvironment(String key, String value) {
        additionalEnvironment.put(key, value)
    }

    private String singleNodeId() {
        def systemModel = configurationProvider.getSystemModel()
        def xsd = getClass().getResource('/META-INF/schema/system-model/system-model.xsd')
        def parser = new JaxbConfigurationParser(SystemModel.class, xsd, getClass().getClassLoader())
        def nodes = parser.read(new BufferedURLConfigurationResource(systemModel.toURI().toURL())).nodes.node
        if (nodes.size() != 1) {
            throw new IllegalArgumentException('Specify nodeId when the system model has multiple nodes')
        }
        return nodes.first().id
    }

    // The startup loop owns the deadline. Each probe must return while JMX is still registering beans.
    @PackageScope
    static boolean isReposeNodeUp(MBeanServerConnection server, String nodeId) {
        def beans = server.queryNames(CONFIGURATION_BEANS, null)
        if (!beans) return false

        Object[] arguments = [nodeId]
        String[] signature = [String.class.name]
        try {
            return server.invoke(beans.first(), 'isNodeReady', arguments, signature)
        } catch (InstanceNotFoundException ignored) {
            // A configuration reload can replace the bean between the query and the invocation.
            return false
        }
    }
}
