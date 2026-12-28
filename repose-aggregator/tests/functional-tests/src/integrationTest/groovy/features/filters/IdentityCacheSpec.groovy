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
package features.filters

import org.joda.time.DateTime
import org.openrepose.framework.test.ReposeValveTest
import org.rackspace.deproxy.Deproxy

import static java.util.concurrent.TimeUnit.NANOSECONDS
import static java.util.concurrent.TimeUnit.SECONDS

abstract class IdentityCacheSpec extends ReposeValveTest {
    // Leave enough time for all 50 concurrent clients to complete their
    // probes before the shortest possible TTL, even on a busy test host.
    private static final int CACHE_SECONDS = 30

    protected void startCache(String filter, String variant, identity) {
        deproxy = new Deproxy()
        deproxy.addEndpoint(properties.targetPort)
        identity.client_token = UUID.randomUUID().toString()
        identity.tokenExpiresAt = DateTime.now().plusDays(1)
        deproxy.addEndpoint(properties.identityPort, 'identity service', null, identity.handler)

        def params = properties.defaultTemplateParams + [cacheSeconds: CACHE_SECONDS]
        def root = "features/filters/$filter"
        repose.configurationProvider.applyConfigs('common', params)
        repose.configurationProvider.applyConfigs("$root/common", params)
        repose.configurationProvider.applyConfigs("$root/cacheoffset", params)
        if (variant != 'configured') {
            repose.configurationProvider.applyConfigs("$root/cacheoffset/$variant", params)
        }
        repose.start()
        waitUntilReadyToServiceRequests('401')
    }

    def cleanup() {
        repose?.stop()
        deproxy?.shutdown()
    }

    protected void verifyCache(identity, int users, int initialCalls, int variance,
                               Closure<Map> headers, Closure<Integer> lookupCount) {
        def request = { user ->
            def chain = deproxy.makeRequest(url: reposeEndpoint, headers: headers("token-$user".toString()))
            assert chain.receivedResponse.code == '200'
            assert chain.handlings.size() == 1
        }

        // Acquire the admin token before starting the short cache windows.
        request('warmup')
        identity.resetCounts()

        // Probe each user's cache as soon as their response arrives. Other users may still be authenticating.
        long midpoint = SECONDS.toNanos(CACHE_SECONDS - variance).intdiv(2)
        long cached = runClients(users) { user ->
            long start = System.nanoTime()
            initialCalls.times { request(user) }
            long validated = System.nanoTime()
            // Probe once immediately and once midway to the earliest possible eviction.
            request(user)
            NANOSECONDS.sleep(midpoint - (System.nanoTime() - start))
            request(user)
            validated
        }.max()
        assert lookupCount() == users

        // Even the last token has expired at the upper bound.
        NANOSECONDS.sleep(cached + SECONDS.toNanos(CACHE_SECONDS + variance) - System.nanoTime())
        runClients(users) { user -> request(user) }
        assert lookupCount() == 2 * users
    }
}
