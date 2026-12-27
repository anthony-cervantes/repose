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
import org.openrepose.commons.config.manager.UpdateListener;
import org.openrepose.commons.config.parser.common.ConfigurationParser;
import org.openrepose.commons.config.parser.jaxb.TemplatingJaxbConfigurationParser;
import org.openrepose.commons.config.resource.ConfigurationResource;
import org.openrepose.commons.config.resource.ConfigurationResourceResolver;
import org.openrepose.commons.config.resource.impl.FileDirectoryResourceResolver;
import org.apache.commons.lang3.StringUtils;
import org.openrepose.core.services.config.ConfigurationService;
import org.openrepose.core.servlet.PowerApiContextException;
import org.openrepose.core.spring.ReposeSpringProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;

import jakarta.annotation.PostConstruct;
import jakarta.inject.Inject;
import jakarta.inject.Named;
import jakarta.xml.bind.JAXBException;
import java.io.FileNotFoundException;
import java.lang.ref.WeakReference;
import java.net.URL;
import java.util.HashMap;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * This class uses configuration info to subscribe and unsubscribe from filters.
 */

@Named
public class ConfigurationServiceImpl implements ConfigurationService {

    private static final Logger LOG = LoggerFactory.getLogger(ConfigurationServiceImpl.class);
    // Neither the configuration class nor its parser should retain a retired EAR's class loader.
    private final Map<Class<?>, Map<URL, WeakReference<ConfigurationParser<?>>>> parsers = new WeakHashMap<>();
    private final String configRoot;
    private final ConfigurationUpdateManager updateManager;
    private ConfigurationResourceResolver resourceResolver;

    @Inject
    public ConfigurationServiceImpl(
            ConfigurationUpdateManager configurationUpdateManager,
            @Value(ReposeSpringProperties.CORE.CONFIG_ROOT) String configRoot
    ) {
        this.updateManager = configurationUpdateManager;
        this.configRoot = configRoot;
    }

    @PostConstruct
    public void init() {
        LOG.debug("Loading configuration files from directory: {}", configRoot);

        //TODO: this should be validated somewhere else, so we can fail at startup sooner
        if (StringUtils.isBlank(configRoot)) {
            throw new PowerApiContextException("Power API requires a configuration directory in a spring property named " +
                    ReposeSpringProperties.CORE.CONFIG_ROOT);
        }

        setResourceResolver(new FileDirectoryResourceResolver(configRoot));
    }

    @Override
    public void destroy() {
        synchronized (parsers) {
            parsers.clear();
        }
        updateManager.destroy();
    }

    @Override
    public ConfigurationResourceResolver getResourceResolver() {
        return this.resourceResolver;
    }

    public void setResourceResolver(ConfigurationResourceResolver resourceResolver) {
        this.resourceResolver = resourceResolver;
    }

    @Override
    public <T> void subscribeTo(String configurationName, UpdateListener<T> listener, Class<T> configurationClass) {
        subscribeTo("", configurationName, null, listener, configurationClass);
    }

    @Override
    public <T> void subscribeTo(String filterName, String configurationName, UpdateListener<T> listener, Class<T> configurationClass) {
        subscribeTo(filterName, configurationName, null, listener, configurationClass);
    }

    @Override
    public <T> void subscribeTo(String configurationName, URL xsdStreamSource, UpdateListener<T> listener, Class<T> configurationClass) {
        subscribeTo("", configurationName, xsdStreamSource, listener, configurationClass);
    }

    @Override
    public <T> void subscribeTo(String filterName, String configurationName, URL xsdStreamSource, UpdateListener<T> listener, Class<T> configurationClass) {
        subscribeTo(filterName, configurationName, listener, getPooledJaxbConfigurationParser(configurationClass, xsdStreamSource), true);
    }

    @Override
    public <T> void subscribeTo(String filterName, String configurationName, UpdateListener<T> listener, ConfigurationParser<T> customParser) {
        subscribeTo(filterName, configurationName, listener, customParser, true);
    }

    @Override
    public <T> void subscribeTo(String filterName, String configurationName, UpdateListener<T> listener, ConfigurationParser<T> customParser, boolean sendNotificationNow) {
        final ConfigurationResource resource = resourceResolver.resolve(configurationName);
        try {
            if (sendNotificationNow) {
                listener.configurationUpdated(customParser.read(resource));
                // Mark the initial version as read before polling for changes.
                resource.updated();
            }
        } catch (Exception ex) {
            if (ex.getCause() instanceof FileNotFoundException) {
                LOG.error("An I/O error has occurred while processing resource {} that is used by filter specified in system-model.cfg.xml - Reason: {}", configurationName, ex.getCause().getMessage());
            } else {
                LOG.error("Configuration update error. Reason: {}", ex.getLocalizedMessage());
                LOG.trace("", ex);
            }
        } finally {
            updateManager.registerListener(listener, resource, customParser, filterName);
        }
    }

    @Override
    public void unsubscribeFrom(String configurationName, UpdateListener listener) {
        updateManager.unregisterListener(listener, resourceResolver.resolve(configurationName));
    }

    @SuppressWarnings("unchecked")
    private <T> ConfigurationParser<T> getPooledJaxbConfigurationParser(Class<T> type, URL schema) {
        synchronized (parsers) {
            Map<URL, WeakReference<ConfigurationParser<?>>> bySchema = parsers.computeIfAbsent(type, key -> new HashMap<>());
            WeakReference<ConfigurationParser<?>> ref = bySchema.get(schema);
            ConfigurationParser<?> cached = ref == null ? null : ref.get();
            if (cached != null) {
                return (ConfigurationParser<T>) cached;
            }

            try {
                ConfigurationParser<T> parser = new TemplatingJaxbConfigurationParser<>(type, schema, type.getClassLoader());
                bySchema.put(schema, new WeakReference<>(parser));
                return parser;
            } catch (JAXBException ex) {
                throw new ConfigurationServiceException("Failed to create a JAXB context for " + type.getName(), ex);
            }
        }
    }
}
