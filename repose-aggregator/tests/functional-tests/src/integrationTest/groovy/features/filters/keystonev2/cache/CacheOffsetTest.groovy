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
package features.filters.keystonev2.cache

import features.filters.IdentityCacheSpec
import org.openrepose.framework.test.mocks.MockIdentityV2Service
import spock.lang.Tag

@Tag("scaffold.category.Identity")
class CacheOffsetTest extends IdentityCacheSpec {
    def "token cache expires after #timeout seconds with #variance seconds of variance (#variant)"() {
        given:
        def identity = new MockIdentityV2Service(properties.identityPort, properties.targetPort)
        startCache('keystonev2', variant, identity)

        expect:
        verifyCache(identity, users, calls, timeout, variance,
                { token -> ['X-Auth-Token': token] },
                { identity.validateTokenCount })

        where:
        variant       | users | calls | timeout | variance
        'configured'  | 50    | 1     | 10      | 6
        'notset'      | 10    | 4     | 5       | 0
        'defaultzero' | 10    | 4     | 5       | 0
    }
}
