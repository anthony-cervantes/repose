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
package features.filters.ratelimiting

import groovy.json.JsonSlurper
import org.rackspace.deproxy.Deproxy
import spock.util.concurrent.PollingConditions

class RateLimitMeasurementUtilities {
    private final Deproxy deproxy
    private final Map<String, String> groupHeaderDefault
    private final Map<String, String> userHeaderDefault
    private final String reposeEndpoint

    RateLimitMeasurementUtilities(Deproxy deproxy, String reposeEndpoint,
                                  Map<String, String> groupHeaderDefault, Map<String, String> userHeaderDefault) {
        this.deproxy = deproxy
        this.groupHeaderDefault = groupHeaderDefault
        this.userHeaderDefault = userHeaderDefault
        this.reposeEndpoint = reposeEndpoint
    }

    String getSpecificUserLimits(Map headers) {
        def response = deproxy.makeRequest(url: reposeEndpoint + '/service2/limits',
            headers: headers + [Accept: 'application/json']).receivedResponse
        assert response.code == '200'
        response.body
    }

    void waitForLimitReset(Map group = groupHeaderDefault) {
        // Read the limit and remaining count from the same response, across at most one minute boundary.
        new PollingConditions(timeout: 75, delay: 1).eventually {
            def body = getSpecificUserLimits(userHeaderDefault + group)
            def limit = new JsonSlurper().parseText(body).limits.rate[0].limit[0]
            assert limit.value != null && limit.remaining == limit.value
        }
    }

    void useAllRemainingRequests(String user, String group, String path) {
        // The all-limits-small and multiregex fixtures each allow three requests per minute.
        exhaustLimit(3) {
            deproxy.makeRequest(url: reposeEndpoint + path,
                headers: ['X-PP-User': user, 'X-PP-Groups': group])
        }
    }

    static void exhaustLimit(int maxAllowed, Closure request) {
        for (int n = 0; n <= maxAllowed; n++) {
            def status = request().receivedResponse.code
            if (status == '413') return
            assert status == '200'
        }
        throw new AssertionError("Still accepting requests after the limit of $maxAllowed")
    }

    static boolean checkAbsoluteLimitJsonResponse(Map json, List expected) {
        def actual = json.limits.rate.limit.flatten().collect { limit ->
            limit.findAll { key, value -> key != 'next-available' }
        }
        // Compare every limit and its multiplicity independently of ordering and the current clock.
        assert actual.countBy { it } == expected.countBy { it }
        true
    }
}
