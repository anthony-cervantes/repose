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

import com.google.common.hash.Hashing;
import org.apache.commons.io.FileUtils;
import org.openrepose.commons.utils.classloader.*;
import org.openrepose.commons.utils.thread.DestroyableThreadWrapper;
import org.openrepose.core.container.config.ContainerConfiguration;
import org.openrepose.core.services.classloader.ClassLoaderManagerService;
import org.openrepose.core.services.config.ConfigurationService;
import org.openrepose.core.services.event.Event;
import org.openrepose.core.services.event.EventListener;
import org.openrepose.core.services.event.EventService;
import org.openrepose.core.services.event.PowerFilterEvent;
import org.openrepose.core.services.event.listener.SingleFireEventListener;
import org.openrepose.core.services.threading.ThreadingService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import jakarta.inject.Inject;
import jakarta.inject.Named;
import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.net.URL;
import java.util.*;

import static com.google.common.io.Files.hash;

/** Tracks deployed EARs by source file and publishes a consistent view of the active applications. */
@Named
public class ArtifactManager implements EventListener<ApplicationArtifactEvent, List<ArtifactDirectoryItem>>, ClassLoaderManagerService {

    private static final Logger LOG = LoggerFactory.getLogger(ArtifactManager.class);

    private final EventService eventService;
    private final ConfigurationService configurationService;
    private final ThreadingService threadingService;
    private final Set<File> deploymentDirs = new HashSet<>();
    private final LinkedHashMap<File, EarClassLoaderContext> artifacts = new LinkedHashMap<>();
    private final ContainerConfigurationListener containerConfigurationListener;
    private volatile List<EarClassLoaderContext> loadedApplications = List.of();
    private DestroyableThreadWrapper watcherThread;

    @Inject
    public ArtifactManager(EventService eventService,
                           ConfigurationService configurationService,
                           ThreadingService threadingService) {
        this.eventService = eventService;
        this.configurationService = configurationService;
        this.threadingService = threadingService;
        this.containerConfigurationListener = new ContainerConfigurationListener(eventService);
    }

    @PostConstruct
    public void init() {
        ArtifactDirectoryWatcher watcher = containerConfigurationListener.getDirWatcher();
        watcherThread = new DestroyableThreadWrapper(threadingService.newThread(watcher, "Artifact Watcher Thread"), watcher);

        URL xsdURL = getClass().getResource("/META-INF/schema/container/container-configuration.xsd");
        configurationService.subscribeTo("container.cfg.xml", xsdURL, containerConfigurationListener, ContainerConfiguration.class);

        eventService.listen(this, ApplicationArtifactEvent.class);

        eventService.listen(new SingleFireEventListener<PowerFilterEvent, Long>(PowerFilterEvent.class) {

            @Override
            public void onlyOnce(Event<PowerFilterEvent, Long> e) {
                watcherThread.start();
            }
        }, PowerFilterEvent.POWER_FILTER_CONFIGURED);
    }

    @Override
    @PreDestroy
    public synchronized void destroy() {
        eventService.squelch(this, ApplicationArtifactEvent.class);
        watcherThread.destroy();
        configurationService.unsubscribeFrom("container.cfg.xml", containerConfigurationListener);
        loadedApplications = List.of();
        artifacts.clear();

        // Older deployments can still serve in-flight requests until shutdown.
        if (containerConfigurationListener.isAutoClean()) {
            deploymentDirs.forEach(ArtifactManager::recursiveDelete);
        }
        deploymentDirs.clear();
    }

    @Override
    public synchronized void onEvent(Event<ApplicationArtifactEvent, List<ArtifactDirectoryItem>> event) {
        List<String> changes;
        try {
            changes = updateArtifacts(event.payload());
        } finally {
            containerConfigurationListener.getDirWatcher().batchProcessed();
        }
        if (!changes.isEmpty()) {
            event.eventManager().newEvent(ApplicationDeploymentEvent.APPLICATION_COLLECTION_MODIFIED, changes);
        }
    }

    private List<String> updateArtifacts(List<ArtifactDirectoryItem> items) {
        Set<String> changed = new LinkedHashSet<>();
        for (ArtifactDirectoryItem item : items) {
            File artifact = new File(item.getPath()).getAbsoluteFile();
            LOG.info("Artifact {}: {}", item.getEvent(), artifact);
            EarClassLoaderContext previous;
            switch (item.getEvent()) {
                case NEW, UPDATED -> {
                    EarClassLoaderContext context = loadArtifact(artifact);
                    if (context == null) {
                        continue;
                    }
                    previous = artifacts.putLast(artifact, context);
                    changed.add(context.getEarDescriptor().getApplicationName());
                }
                case DELETED -> previous = artifacts.remove(artifact);
                default -> throw new IllegalArgumentException("Unexpected artifact change: " + item.getEvent());
            }
            if (previous != null) {
                changed.add(previous.getEarDescriptor().getApplicationName());
            }
        }

        if (changed.isEmpty()) {
            return List.of();
        }

        // Newest version wins. Report duplicates only if both files still exist after the whole batch.
        Map<String, EarClassLoaderContext> applications = new LinkedHashMap<>();
        List<String> notification = new ArrayList<>();
        for (EarClassLoaderContext context : artifacts.values()) {
            String name = context.getEarDescriptor().getApplicationName();
            if (applications.put(name, context) != null) {
                notification.add(name);
                changed.add(name);
            }
        }
        loadedApplications = List.copyOf(applications.values());
        notification.addAll(changed);
        return notification;
    }

    private EarClassLoaderContext loadArtifact(File artifact) {
        File deploymentDir = new File(containerConfigurationListener.getDeploymentDirectory(), hashFile(artifact));
        deploymentDirs.add(deploymentDir);
        try {
            deploymentDir.mkdirs();
            containerConfigurationListener.validateDeploymentDirectory();
            EarClassProvider provider = new EarClassProvider(artifact, deploymentDir);
            ClassLoader loader = provider.getClassLoader();
            return new ReallySimpleEarClassLoaderContext(provider.getEarDescriptor(), loader);
        } catch (EarProcessingException e) {
            LOG.error("Failure in loading artifact, {}", artifact, e);
            return null;
        }
    }

    @Override
    public boolean hasFilter(String filterName) {
        return loadedApplications.stream().anyMatch(ctx -> ctx.getEarDescriptor().getRegisteredFilters().containsKey(filterName));
    }

    @Override
    public synchronized boolean allArtifactsLoaded() {
        return containerConfigurationListener.getDirWatcher().isCurrent();
    }

    @Override
    public Collection<EarClassLoaderContext> getLoadedApplications() {
        return loadedApplications;
    }

    private String hashFile(File file) {
        try {
            return hash(file, Hashing.murmur3_128()).toString();
        } catch (IOException ioe) {
            LOG.error("Falling back to UUID due to failure to hash: {}", file.getAbsolutePath(), ioe);
            return UUID.randomUUID().toString();
        }
    }

    private static void recursiveDelete(File file) {
        try {
            FileUtils.forceDelete(file);
        } catch (FileNotFoundException fnfe) {
            // Intentionally ignoring this exception
        } catch (IOException ioe) {
            LOG.warn("Failure to clean deployment directory on Repose shutdown", ioe);
        }
    }
}
