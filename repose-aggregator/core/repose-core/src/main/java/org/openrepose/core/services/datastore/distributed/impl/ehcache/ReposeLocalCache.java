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

import org.apache.commons.lang3.StringUtils;
import org.openrepose.commons.utils.encoding.UUIDEncodingProvider;
import org.openrepose.core.services.datastore.Datastore;
import org.openrepose.core.services.datastore.DatastoreService;
import org.openrepose.core.services.datastore.hash.MD5MessageDigestFactory;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jmx.export.annotation.ManagedOperation;
import org.springframework.jmx.export.annotation.ManagedResource;

import jakarta.inject.Inject;
import jakarta.inject.Named;
import java.nio.charset.StandardCharsets;
import java.security.NoSuchAlgorithmException;

@Named("reposeLocalDatastore")
@ManagedResource(description = "Repose local datastore MBean.")
public class ReposeLocalCache implements ReposeLocalCacheMBean {

    private static final Logger LOG = LoggerFactory.getLogger(ReposeLocalCache.class);
    private static final String AUTH_TOKEN_CACHE_PREFIX = "openstack.identity.token";
    private static final String AUTH_GROUP_CACHE_PREFIX = "openstack.identity.group";
    private final DatastoreService datastoreService;

    @Inject
    public ReposeLocalCache(DatastoreService datastoreService) {
        this.datastoreService = datastoreService;
    }

    private boolean removeIdentityEntry(String prefix, String tenantId, String token) {
        String key = StringUtils.isNotBlank(tenantId) ? tenantId + ":" + token : token;
        return datastoreService.getDefaultDatastore().remove(prefix + "." + key);
    }

    private String getEncodedUserCacheKey(String user) throws NoSuchAlgorithmException {
        final byte[] hashBytes =
                MD5MessageDigestFactory.getInstance().newMessageDigest().digest(user.getBytes(StandardCharsets.UTF_8));

        return UUIDEncodingProvider.getInstance().encode(hashBytes);
    }

    @Override
    @ManagedOperation
    public boolean removeTokenAndRoles(String tenantId, String token) {
        boolean removed = removeIdentityEntry(AUTH_TOKEN_CACHE_PREFIX, tenantId, token);

        LOG.info("Removed token from cache: " + removed +
                (StringUtils.isNotBlank(tenantId) ? " (" + tenantId + ")" : ""));

        return removed;
    }

    @Override
    @ManagedOperation
    public boolean removeGroups(String tenantId, String token) {
        boolean removed = removeIdentityEntry(AUTH_GROUP_CACHE_PREFIX, tenantId, token);

        LOG.info("Removed groups from cache: " + removed +
                (StringUtils.isNotBlank(tenantId) ? " (" + tenantId + ")" : ""));

        return removed;
    }

    @Override
    @ManagedOperation
    public boolean removeLimits(String userId) {
        Datastore datastore = datastoreService.getDefaultDatastore();
        if (datastore.remove(userId)) {
            return true;
        }
        try {
            boolean removed = datastore.remove(getEncodedUserCacheKey(userId));
            LOG.info("Removed rate limits from cache: {}{}", removed,
                    StringUtils.isNotBlank(userId) ? " (" + userId + ")" : "");
            return removed;
        } catch (NoSuchAlgorithmException e) {
            LOG.error("Your instance of the Java Runtime Environment does not support the MD5 hash algorithm.", e);
            return false;
        }
    }

    @Override
    @ManagedOperation
    public void removeAllCacheData() {
        datastoreService.getDefaultDatastore().removeAll();
    }
}
