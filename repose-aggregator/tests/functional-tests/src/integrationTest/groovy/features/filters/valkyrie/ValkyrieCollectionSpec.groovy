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
package features.filters.valkyrie

import groovy.json.JsonOutput
import org.rackspace.deproxy.MessageChain
import org.rackspace.deproxy.Response

abstract class ValkyrieCollectionSpec extends ValkyrieSpec {
    protected static final String DEVICE_ONE = '520707'
    protected static final String DEVICE_TWO = '520708'
    protected static final String DEVICES = collection(false)
    protected static final String WITH_INVALID_IDS = collection(true)

    protected MessageChain requestResources(String method, String first, String second, String body = DEVICES) {
        fakeIdentityService.client_token = UUID.randomUUID().toString()
        fakeIdentityService.client_tenantid = randomTenant()
        fakeValkyrie.device_id = first
        fakeValkyrie.device_id2 = second
        fakeValkyrie.device_perm = 'view_product'
        deproxy.makeRequest(url: reposeEndpoint + '/resources', method: method,
            headers: ['content-type': 'application/json', 'X-Auth-Token': fakeIdentityService.client_token, 'x-contact-id': '123456'],
            defaultHandler: { new Response(200, 'OK', ['content-type': 'application/json'], body) })
    }

    private static String collection(boolean includeInvalid) {
        String base = 'http://core.rackspace.com/accounts/123456/devices'
        def defaults = [ip_addresses: null, metadata: null, managed: false, agent_id: null,
                        active_suppressions: [], scheduled_suppressions: [], created_at: 1411055897191L, updated_at: 1411055897191L]
        def values = [
            defaults + [id: 'en6bShuX7a', label: 'brad@morgabra.com', uri: "$base/$DEVICE_ONE",
                        metadata: [userId: '325742', email: 'brad@morgabra.com'],
                        agent_id: 'e333a7d9-6f98-43ea-aed3-52bd06ab929f', created_at: 1405963090100L, updated_at: 1409247144717L],
            defaults + [id: 'enADqSly1y', label: 'test', uri: "$base/$DEVICE_TWO"]
        ]
        if (includeInvalid) {
            values.add(defaults + [id: 'enADqSly1x', label: 'test2', uri: null])
            values.add(defaults + [id: 'enADqSly1z', label: 'test3', uri: 'foo/bar'])
            values.add(defaults + [id: 'enADqSly11', label: 'test3', uri: 'http://core.rackspace.com/account/123456'])
        }

        // The malformed fixture deliberately has five items and a stale count of four.
        int count = includeInvalid ? 4 : 2
        JsonOutput.toJson(values: values, metadata: [count: count, limit: count, marker: null, next_marker: 'enB11JvqNv',
            next_href: 'https://monitoring.api.rackspacecloud.com/v1.0/731078/entities?limit=2&marker=enB11JvqNv'])
    }
}
