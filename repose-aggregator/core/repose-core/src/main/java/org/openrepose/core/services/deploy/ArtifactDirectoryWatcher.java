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
package org.openrepose.core.services.deploy;

import org.openrepose.commons.utils.Destroyable;
import org.openrepose.core.services.event.EventService;

import java.io.File;
import java.util.*;

public class ArtifactDirectoryWatcher implements Runnable, Destroyable {
    private final EventService eventService;
    private final Map<File, Long> modificationTimes = new HashMap<>();
    private int checkIntervalInMilliseconds = 12000;
    private File artifactDirectory;
    private int pendingBatches;
    private boolean shouldContinue = true;

    public ArtifactDirectoryWatcher(EventService eventService) {
        this.eventService = eventService;
    }

    public synchronized void updateCheckInterval(int checkInterval) {
        checkIntervalInMilliseconds = checkInterval;
    }

    public synchronized void updateArtifactDirectoryLocation(File newArtifactDirectory) {
        artifactDirectory = newArtifactDirectory;
    }

    @Override
    public synchronized void run() {
        while (shouldContinue) {
            checkArtifacts();
            try {
                wait(checkIntervalInMilliseconds);
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
                return;
            }
        }
    }

    // An unchanged directory may still have a batch waiting in the event queue.
    synchronized boolean isCurrent() {
        return !checkArtifacts() && pendingBatches == 0;
    }

    synchronized void batchProcessed() {
        if (pendingBatches > 0) {
            pendingBatches--;
        }
    }

    public synchronized boolean checkArtifacts() {
        if (artifactDirectory == null) {
            throw new DeploymentDirectoryNotFoundException("No artifact directory configured in container.cfg.xml");
        }
        File[] files = artifactDirectory.getAbsoluteFile().listFiles(EarFilenameFilter.getInstance());
        if (files == null) {
            throw new DeploymentDirectoryNotFoundException("Cannot list artifact directory " + artifactDirectory);
        }

        Set<File> removed = new HashSet<>(modificationTimes.keySet());
        List<ArtifactDirectoryItem> changes = new ArrayList<>();
        for (File file : files) {
            removed.remove(file);
            long modified = file.lastModified();
            Long previous = modificationTimes.put(file, modified);
            if (previous == null || previous != modified) {
                ApplicationArtifactEvent type = previous == null ? ApplicationArtifactEvent.NEW : ApplicationArtifactEvent.UPDATED;
                changes.add(new ArtifactDirectoryItem(type, file.getPath()));
            }
        }

        for (File file : removed) {
            modificationTimes.remove(file);
            changes.add(new ArtifactDirectoryItem(ApplicationArtifactEvent.DELETED, file.getPath()));
        }

        if (changes.isEmpty()) {
            return false;
        }
        pendingBatches++;
        eventService.newEvent(ApplicationArtifactEvent.ARTIFACTS_MODIFIED, changes);
        return true;
    }

    @Override
    public synchronized void destroy() {
        shouldContinue = false;
        notifyAll();
    }
}
