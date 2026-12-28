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

import org.junit.Test;
import org.openrepose.core.services.ratelimit.cache.CachedRateLimit;
import org.openrepose.core.services.ratelimit.config.*;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotSame;

public class RateLimitListBuilderTest extends RateLimitServiceTestContext {
    @Test
    public void shouldConstructLiveLimits() {
        List<HttpMethod> methods = List.of(HttpMethod.GET, HttpMethod.PUT, HttpMethod.POST, HttpMethod.DELETE);
        ConfiguredLimitGroup group = new ConfiguredLimitGroup();
        group.getLimit().add(newLimitConfig(SIMPLE_ID, SIMPLE_URI, SIMPLE_URI_REGEX, methods, List.of()));
        group.getLimit().add(newLimitConfig(COMPLEX_ID, COMPLEX_URI, COMPLEX_URI_REGEX, methods, List.of()));
        group.getLimit().add(newLimitConfig("empty", "/methods/empty/*", "/methods/empty/.*", List.of(), List.of()));
        group.getLimit().add(newLimitConfig("all", "/methods/all/*", "/methods/all/.*", List.of(HttpMethod.ALL), List.of()));

        Map<String, CachedRateLimit> cache = new LinkedHashMap<>();
        for (ConfiguredRatelimit config : group.getLimit()) {
            int count = config.getHttpMethods().size() == 4 ? 1 : 5;
            cache.put(config.getId(), new CachedRateLimit(config, count));
        }

        RateLimitList result = new RateLimitListBuilder(cache, group).toRateLimitList();
        assertEquals(4, result.getRate().size());
        for (ResourceRateLimits resource : result.getRate()) {
            boolean all = resource.getUri().startsWith("/methods/");
            assertEquals(all ? List.of(HttpMethod.ALL) : methods, resource.getLimit().stream().map(RateLimit::getVerb).toList());
            for (RateLimit limit : resource.getLimit()) {
                assertEquals(all ? 15 : 19, limit.getRemaining());
            }
        }
    }

    @Test
    public void repeatedQueriesUseTheFirstMatchingCaptureAndReturnIndependentSnapshots() {
        ConfiguredRatelimit config = newLimitConfig(SIMPLE_ID, SIMPLE_URI, SIMPLE_URI_REGEX, List.of(), List.of());
        ConfiguredLimitGroup group = new ConfiguredLimitGroup();
        group.getLimit().add(config);
        Map<String, CachedRateLimit> cache = new LinkedHashMap<>();
        RateLimitListBuilder builder = new RateLimitListBuilder(cache, List.of(group));
        ResourceRateLimits initial = builder.toRateLimitList().getRate().getFirst();

        CachedRateLimit first = new CachedRateLimit(config, 2);
        cache.put("capture-a", first);
        cache.put("capture-b", new CachedRateLimit(config, 9));
        ResourceRateLimits updated = builder.toRateLimitList().getRate().getFirst();

        assertNotSame(initial, updated);
        assertEquals(1, initial.getLimit().size());
        assertEquals(20, initial.getLimit().getFirst().getRemaining());
        assertEquals(1, updated.getLimit().size());
        RateLimit limit = updated.getLimit().getFirst();
        assertEquals(18, limit.getRemaining());
        assertEquals(first.getNextExpirationTime(), limit.getNextAvailable().toGregorianCalendar().getTimeInMillis());
    }
}
