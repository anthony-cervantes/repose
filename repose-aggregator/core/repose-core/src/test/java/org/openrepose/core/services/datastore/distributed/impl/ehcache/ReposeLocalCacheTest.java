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
package org.openrepose.core.services.datastore.distributed.impl.ehcache;

import org.junit.After;
import org.junit.Test;
import org.openrepose.core.services.datastore.Datastore;
import org.openrepose.core.services.datastore.DatastoreService;
import org.openrepose.core.services.datastore.impl.DatastoreServiceImpl;

import static org.junit.Assert.*;

public class ReposeLocalCacheTest {
    private final DatastoreService service = new DatastoreServiceImpl();
    private final Datastore datastore = service.getDefaultDatastore();
    private final ReposeLocalCache cache = new ReposeLocalCache(service);

    @After
    public void tearDown() {
        service.shutdown();
    }

    @Test
    public void removesOnlyTheRequestedTenantsToken() {
        datastore.put("openstack.identity.token.tenant:token", "first");
        datastore.put("openstack.identity.token.other:token", "second");

        assertTrue(cache.removeTokenAndRoles("tenant", "token"));
        assertFalse(cache.removeTokenAndRoles("tenant", "token"));
        assertEquals("second", datastore.get("openstack.identity.token.other:token"));
    }

    @Test
    public void removesGroupsWithoutATenant() {
        datastore.put("openstack.identity.group.token", "groups");

        assertTrue(cache.removeGroups("", "token"));
        assertFalse(cache.removeGroups(null, "token"));
    }

    @Test
    public void removesLimitsForTheSpecifiedUser() {
        datastore.put("user", "limit");

        assertTrue(cache.removeLimits("user"));
        assertFalse(cache.removeLimits("user"));
    }

    @Test
    public void removesAllEntries() {
        datastore.put("a", "one");
        datastore.put("b", "two");

        cache.removeAllCacheData();

        assertNull(datastore.get("a"));
        assertNull(datastore.get("b"));
    }
}
