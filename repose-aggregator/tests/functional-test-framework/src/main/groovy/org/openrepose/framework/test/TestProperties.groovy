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

class TestProperties {
    private static final Properties SETTINGS = readSettings()

    String runDirectory
    String configDirectory
    String logFile
    String logFilePattern
    String configTemplates
    String reposeVersion
    String reposeHome
    String testRootDirectory

    String getReposeEndpoint() {
        return "http://${targetHostname}:${reposePort}"
    }

    String reposeJar
    int reposePort

    // Property settings that aren't set for every test
    int targetPort
    int targetPort2
    int identityPort
    int identityPort2
    int valkyriePort
    int atomPort
    int atomPort2
    int phonehomePort
    int collectorTracingPort
    int agentTracingPort
    String targetHostname

    PortFinder portFinder = PortFinder.instance

    private static Properties readSettings() {
        def properties = new Properties()
        for (String name in ['default-repose-test.properties', 'repose-test.properties']) {
            URL resource = TestProperties.classLoader.getResource(name)
            if (!resource) throw new FileNotFoundException("Missing test properties: $name")
            resource.withInputStream { properties.load(it) }
        }

        properties
    }

    private static String homeFor(String testRunDirectory) {
        testRunDirectory ? "${SETTINGS.getProperty('test.root.directory')}/test-homes/$testRunDirectory" :
            SETTINGS.getProperty('repose.home')
    }

    static String logFileFor(String testRunDirectory) {
        homeFor(testRunDirectory) + SETTINGS.getProperty('repose.log.name')
    }

    TestProperties(String testRunDirectory = null) {
        def properties = SETTINGS
        testRootDirectory = properties.getProperty('test.root.directory')
        reposeHome = properties.getProperty('repose.home')
        runDirectory = homeFor(testRunDirectory)
        configDirectory = runDirectory + properties.getProperty('repose.config.directory')
        configTemplates = properties.getProperty('repose.config.templates')
        logFile = logFileFor(testRunDirectory)
        logFilePattern = runDirectory + properties.getProperty('repose.log.pattern')
        reposeJar = properties.getProperty('repose.jar')
        reposeVersion = properties.getProperty('repose.version')
        targetHostname = properties.getProperty('target.hostname')

        def workerProperty = properties.getProperty('port.finder.property.name.worker.id')
        long workerId = System.getProperty(workerProperty, '1') as long
        portFinder.startPort = properties.getProperty('port.finder.port.start') as int
        portFinder.maxPort = properties.getProperty('port.finder.port.max') as int
        portFinder.workerOffset = workerId * (properties.getProperty('port.finder.port.range') as int)

        reposePort = portFinder.getNextOpenPort()
        targetPort = portFinder.getNextOpenPort()
        targetPort2 = portFinder.getNextOpenPort()
        identityPort = portFinder.getNextOpenPort()
        identityPort2 = portFinder.getNextOpenPort()
        valkyriePort = portFinder.getNextOpenPort()
        atomPort = portFinder.getNextOpenPort()
        atomPort2 = portFinder.getNextOpenPort()
        phonehomePort = portFinder.getNextOpenPort()
        collectorTracingPort = portFinder.getNextOpenPort()
        agentTracingPort = portFinder.getNextOpenPort()
    }

    def getDefaultTemplateParams() {
        return [
            reposePort               : reposePort,
            targetPort               : targetPort,
            targetPort1              : targetPort,
            targetPort2              : targetPort2,
            identityPort             : identityPort,
            identityPort2            : identityPort2,
            atomPort                 : atomPort,
            atomPort2                : atomPort2,
            targetHostname           : targetHostname,
            logFile                  : logFile,
            logFileName              : logFile,
            reposeLog                : logFile,
            'repose.log.name'        : logFile,
            'repose.log.pattern'     : logFilePattern,
            reposeHome               : reposeHome,
            'repose.home'            : reposeHome,
            configDirectory          : configDirectory,
            'repose.config.directory': configDirectory,
            'test.root.directory'    : testRootDirectory,
            'valkyriePort'           : valkyriePort,
            'phonehomePort'          : phonehomePort,
            'repose.run.directory'   : runDirectory,
        ]
    }

}
