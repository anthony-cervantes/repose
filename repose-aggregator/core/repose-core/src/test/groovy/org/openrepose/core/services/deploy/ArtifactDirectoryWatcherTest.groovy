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

import org.openrepose.core.services.event.EventService
import spock.lang.Specification
import spock.lang.TempDir

import static org.openrepose.core.services.deploy.ApplicationArtifactEvent.*

class ArtifactDirectoryWatcherTest extends Specification {
    @TempDir File root
    EventService events = Mock()
    ArtifactDirectoryWatcher watcher = new ArtifactDirectoryWatcher(events)

    def setup() {
        watcher.updateArtifactDirectoryLocation(root)
    }

    def "only send an event when EAR files change"() {
        given:
        def ear = new File(root, 'filter.ear')
        new File(root, 'notes.txt').text = 'ignore'

        expect:
        !watcher.checkArtifacts()

        when:
        ear.text = 'initial'
        assert watcher.checkArtifacts()

        then:
        1 * events.newEvent(ARTIFACTS_MODIFIED, { it*.event == [NEW] && it*.path == [ear.absolutePath] })
        !watcher.checkArtifacts()

        when:
        assert ear.setLastModified(ear.lastModified() + 60000)
        assert watcher.checkArtifacts()

        then:
        1 * events.newEvent(ARTIFACTS_MODIFIED, { it*.event == [UPDATED] })
        !watcher.checkArtifacts()

        when:
        assert ear.delete()
        assert watcher.checkArtifacts()

        then:
        1 * events.newEvent(ARTIFACTS_MODIFIED, { it*.event == [DELETED] && it*.path == [ear.absolutePath] })
        !watcher.checkArtifacts()
    }

    def "wait for queued changes before reporting that the loaded artifacts are current"() {
        given:
        new File(root, 'one.ear').text = 'one'
        assert watcher.checkArtifacts()
        new File(root, 'two.EAR').text = 'two'
        assert watcher.checkArtifacts()

        expect:
        !watcher.current

        when:
        watcher.batchProcessed()

        then:
        !watcher.current

        when:
        watcher.batchProcessed()

        then:
        watcher.current
    }

    def "give a configuration error if the artifact directory cannot be listed"() {
        when:
        watcher.updateArtifactDirectoryLocation(new File(root, 'missing'))
        watcher.checkArtifacts()

        then:
        thrown(DeploymentDirectoryNotFoundException)
    }

    def "switching directories detects a replacement with the same name and timestamp"() {
        given:
        def first = new File(root, 'bundle.ear')
        def folder = new File(root, 'next')
        folder.mkdir()
        def second = new File(folder, first.name)
        first.text = 'old'
        second.text = 'new'
        assert first.setLastModified(1500000000000L)
        assert second.setLastModified(first.lastModified())
        watcher.checkArtifacts()

        when:
        watcher.updateArtifactDirectoryLocation(folder)
        assert watcher.checkArtifacts()

        then:
        1 * events.newEvent(ARTIFACTS_MODIFIED, { changes ->
            changes.collectEntries { [(it.path): it.event] } == [(first.absolutePath): DELETED, (second.absolutePath): NEW]
        })
    }
}
