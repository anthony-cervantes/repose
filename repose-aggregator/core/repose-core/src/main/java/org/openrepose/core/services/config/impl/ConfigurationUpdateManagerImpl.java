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
package org.openrepose.core.services.config.impl;

import org.openrepose.commons.config.manager.ConfigurationUpdateManager;
import org.openrepose.commons.config.manager.UpdateFailedException;
import org.openrepose.commons.config.manager.UpdateListener;
import org.openrepose.commons.config.parser.common.ConfigurationParser;
import org.openrepose.commons.config.resource.ConfigurationResource;
import org.openrepose.commons.utils.thread.DestroyableThreadWrapper;
import org.openrepose.commons.utils.thread.Poller;
import org.openrepose.core.services.event.Event;
import org.openrepose.core.services.event.EventListener;
import org.openrepose.core.services.event.EventService;
import org.openrepose.core.services.threading.ThreadingService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import jakarta.inject.Inject;
import jakarta.inject.Named;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Named
public class ConfigurationUpdateManagerImpl implements ConfigurationUpdateManager, EventListener<ConfigurationEvent, ConfigurationResource> {

    private static final Logger LOG = LoggerFactory.getLogger(ConfigurationUpdateManagerImpl.class);

    private final Map<String, WatchedResource> resources = new HashMap<>();
    private final EventService eventManager;
    private final DestroyableThreadWrapper watcher;

    @Inject
    public ConfigurationUpdateManagerImpl(EventService eventManager, ThreadingService threadingService) {
        this.eventManager = eventManager;
        Poller poller = new Poller(this::poll, 15000);
        watcher = new DestroyableThreadWrapper(threadingService.newThread(poller, "Configuration Watcher Thread"), poller);
    }

    @PostConstruct
    public void initialize() {
        eventManager.listen(this, ConfigurationEvent.class);
        watcher.start();
    }

    @PreDestroy
    @Override
    public void destroy() {
        eventManager.squelch(this, ConfigurationEvent.class);
        watcher.destroy();
        synchronized (this) {
            resources.clear();
        }
    }

    @Override
    public synchronized <T> void registerListener(UpdateListener<T> listener, ConfigurationResource resource,
                                                   ConfigurationParser<T> parser, String filterName) {
        WatchedResource watched = resources.computeIfAbsent(resource.name(), key -> new WatchedResource(resource, new ArrayList<>()));
        watched.remove(listener);
        watched.subscriptions().add(new Subscription<>(new WeakReference<>(listener), parser));
    }

    @Override
    public synchronized <T> void unregisterListener(UpdateListener<T> listener, ConfigurationResource resource) {
        WatchedResource watched = resources.get(resource.name());
        if (watched != null) {
            watched.remove(listener);
            if (watched.subscriptions().isEmpty()) {
                resources.remove(resource.name());
            }
        }
    }

    private void poll() {
        List<ConfigurationResource> snapshot = new ArrayList<>();
        synchronized (this) {
            resources.values().removeIf(watched -> {
                watched.subscriptions().removeIf(subscription -> subscription.listener().refersTo(null));
                return watched.subscriptions().isEmpty();
            });
            resources.values().forEach(watched -> snapshot.add(watched.resource()));
        }
        for (ConfigurationResource resource : snapshot) {
            try {
                if (resource.updated()) {
                    eventManager.newEvent(ConfigurationEvent.UPDATE, resource);
                    LOG.info("Updated {}", resource.name());
                }
            } catch (Exception ex) {
                // Configuration files may appear after startup. Keep watching for the next update.
                LOG.trace("Error updating resource: {}", resource.name(), ex);
            }
        }
    }

    @Override
    public void onEvent(Event<ConfigurationEvent, ConfigurationResource> event) {
        ConfigurationResource resource = event.payload();
        List<Subscription<?>> subscriptions;
        synchronized (this) {
            WatchedResource watched = resources.get(resource.name());
            if (watched == null || watched.resource() != resource) {
                return; // The watch ended while this event was queued.
            }
            subscriptions = List.copyOf(watched.subscriptions());
        }
        LOG.info("Configuration event triggered for: {}", resource.name());
        for (Subscription<?> subscription : subscriptions) {
            try {
                subscription.update(resource);
            } catch (Exception ex) {
                LOG.error("Configuration update error. Reason: {}", ex.getLocalizedMessage());
                LOG.trace("", ex);
            }
        }
    }

    private record WatchedResource(ConfigurationResource resource, List<Subscription<?>> subscriptions) {
        void remove(UpdateListener<?> listener) {
            subscriptions.removeIf(s -> s.listener().refersTo(null) || s.listener().get() == listener);
        }
    }

    private record Subscription<T>(WeakReference<UpdateListener<T>> listener, ConfigurationParser<T> parser) {
        void update(ConfigurationResource resource) throws UpdateFailedException {
            UpdateListener<T> target = listener.get();
            if (target != null) {
                T configuration = parser.read(resource);
                target.configurationUpdated(configuration);
                LOG.debug("Configuration Updated: {}", configuration);
            }
        }
    }
}
