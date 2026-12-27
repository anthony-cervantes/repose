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
package org.openrepose.core.services.deploy

import org.openrepose.core.container.config.ArtifactDirectory
import org.openrepose.core.container.config.ContainerConfiguration
import org.openrepose.core.container.config.DeploymentConfiguration
import org.openrepose.core.container.config.DeploymentDirectory
import org.openrepose.core.services.config.ConfigurationService
import org.openrepose.core.services.event.EventService
import org.openrepose.core.services.event.impl.SimpleEvent
import org.openrepose.core.services.threading.impl.ThreadingServiceImpl
import spock.lang.Specification
import spock.lang.TempDir

import java.nio.file.Files
import java.nio.file.StandardCopyOption

import static org.openrepose.core.services.deploy.ApplicationArtifactEvent.*
import static org.openrepose.core.services.deploy.ApplicationDeploymentEvent.APPLICATION_COLLECTION_MODIFIED

class ArtifactManagerTest extends Specification {
    private static final String APP = 'core-test-filter-bundle'

    @TempDir File root
    File deployments
    EventService events = Mock()
    ConfigurationService configuration = Stub()
    ArtifactManager manager
    Properties ears = new Properties()

    def setup() {
        getClass().getResourceAsStream('/test.properties').withCloseable { ears.load(it) }
        deployments = new File(root, 'deployed')
        deployments.mkdirs()
        def container = new ContainerConfiguration(deploymentConfig: new DeploymentConfiguration(
            deploymentDirectory: new DeploymentDirectory(value: deployments.path, autoClean: true),
            artifactDirectory: new ArtifactDirectory(value: root.path)))
        configuration.subscribeTo('container.cfg.xml', _, _, ContainerConfiguration) >> { args ->
            args[2].configurationUpdated(container)
        }
        manager = new ArtifactManager(events, configuration, new ThreadingServiceImpl())
        manager.init()
    }

    def cleanup() {
        manager?.destroy()
    }

    private File install(String bundle, String target = 'app.ear') {
        def source = new File(ears.earFilesLocation, "${bundle}-${ears.earFilesVersion}.ear")
        def file = new File(root, target)
        Files.copy(source.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING)
        file
    }

    private void change(Map<File, ApplicationArtifactEvent> changes) {
        def items = changes.collect { file, type -> new ArtifactDirectoryItem(type, file.absolutePath) }
        manager.onEvent(new SimpleEvent(ARTIFACTS_MODIFIED, items, events))
    }

    private Set<String> deployedFilters() {
        manager.loadedApplications.first().earDescriptor.registeredFilters.keySet()
    }

    def "refresh the available filters and clean every deployed version on shutdown"() {
        given:
        def marker = new File(deployments, 'keep')
        marker.text = 'untouched'
        def original = install(APP)
        change([(original): NEW])
        def initial = manager.loadedApplications
        assert 'test-filter' in deployedFilters()

        when:
        change([(install('second-filter-bundle')): UPDATED])

        then:
        deployedFilters() == ['second-filter'] as Set
        initial.first().earDescriptor.registeredFilters.containsKey('test-filter')

        when:
        manager.destroy()
        manager = null

        then:
        deployments.list() as Set == ['keep'] as Set
    }

    def "a replacement at a new path sends one change and deletion forgets the last version"() {
        given:
        def original = install(APP)
        change([(original): NEW])
        assert original.delete()
        def replacement = install('second-filter-bundle', 'next.ear')

        when:
        change([(replacement): NEW, (original): DELETED])

        then:
        1 * events.newEvent(APPLICATION_COLLECTION_MODIFIED, [APP])
        deployedFilters() == ['second-filter'] as Set

        when:
        assert replacement.delete()
        change([(replacement): DELETED])

        then:
        1 * events.newEvent(APPLICATION_COLLECTION_MODIFIED, [APP])
        manager.loadedApplications.isEmpty()

        when:
        change([(replacement): DELETED])

        then:
        0 * events.newEvent(_, _)
    }

    def "removing a duplicate exposes the remaining version again"() {
        given:
        def one = install(APP)
        def two = install('second-filter-bundle', 'extra.ear')

        when:
        change([(one): NEW, (two): NEW])

        then:
        1 * events.newEvent(APPLICATION_COLLECTION_MODIFIED, [APP, APP])
        manager.loadedApplications.size() == 1
        deployedFilters() == ['second-filter'] as Set

        when:
        assert two.delete()
        change([(two): DELETED])

        then:
        1 * events.newEvent(APPLICATION_COLLECTION_MODIFIED, [APP])
        'test-filter' in deployedFilters()
        !deployedFilters().contains('second-filter')
    }
}
