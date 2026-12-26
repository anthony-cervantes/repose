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
package org.openrepose.core.services.ratelimit;

import org.openrepose.core.services.ratelimit.cache.CachedRateLimit;
import org.openrepose.core.services.ratelimit.config.*;

import javax.xml.datatype.DatatypeFactory;
import java.util.*;

public class RateLimitListBuilder {
    private static final DatatypeFactory DATATYPE_FACTORY = DatatypeFactory.newDefaultInstance();

    private final Map<String, CachedRateLimit> cachedRateLimits;
    private final List<ConfiguredLimitGroup> configuredLimitGroups;

    public RateLimitListBuilder(Map<String, CachedRateLimit> cachedRateLimits, ConfiguredLimitGroup configuredLimitGroup) {
        this(cachedRateLimits, Collections.singletonList(configuredLimitGroup));
    }

    public RateLimitListBuilder(Map<String, CachedRateLimit> cachedRateLimits, List<ConfiguredLimitGroup> configuredLimitGroups) {
        this.cachedRateLimits = cachedRateLimits;
        this.configuredLimitGroups = configuredLimitGroups;
    }

    public RateLimitList toRateLimitList() {
        // Cache keys can include capture groups. Preserve the first match for each configuration.
        Map<String, CachedRateLimit> byId = new HashMap<>();
        for (CachedRateLimit cached : cachedRateLimits.values()) {
            byId.putIfAbsent(cached.getConfigId(), cached);
        }

        Map<String, ResourceRateLimits> resources = new HashMap<>();
        GregorianCalendar nextAvailable = new GregorianCalendar(TimeZone.getTimeZone("GMT"));
        for (ConfiguredLimitGroup group : configuredLimitGroups) {
            for (ConfiguredRatelimit config : group.getLimit()) {
                ResourceRateLimits resource = resources.computeIfAbsent(config.getId(), id -> newResource(config));
                appendLimits(resource, config, byId.get(config.getId()), nextAvailable);
            }
        }

        RateLimitList result = new RateLimitList();
        result.getRate().addAll(resources.values());
        return result;
    }

    private static ResourceRateLimits newResource(ConfiguredRatelimit config) {
        ResourceRateLimits resource = new ResourceRateLimits();
        resource.setRegex(config.getUriRegex());
        resource.setUri(config.getUri());
        return resource;
    }

    private static void appendLimits(ResourceRateLimits resource, ConfiguredRatelimit config,
                                     CachedRateLimit cached, GregorianCalendar nextAvailable) {
        nextAvailable.setTimeInMillis(cached == null ? System.currentTimeMillis() : cached.getNextExpirationTime());
        int remaining = cached == null ? config.getValue() : cached.maxAmount() - cached.amount();
        List<HttpMethod> methods = config.getHttpMethods();
        for (HttpMethod method : methods.isEmpty() ? List.of(HttpMethod.ALL) : methods) {
            RateLimit limit = new RateLimit();
            limit.setValue(config.getValue());
            limit.setUnit(config.getUnit());
            limit.setVerb(method);
            limit.setRemaining(remaining);
            limit.setNextAvailable(DATATYPE_FACTORY.newXMLGregorianCalendar(nextAvailable));
            resource.getLimit().add(limit);
        }
    }
}
