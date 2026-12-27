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
package org.openrepose.core.services.healthcheck.impl;

import org.openrepose.core.services.healthcheck.HealthCheckReport;
import org.openrepose.core.services.healthcheck.HealthCheckService;
import org.openrepose.core.services.healthcheck.HealthCheckServiceProxy;
import org.openrepose.core.services.healthcheck.Severity;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import jakarta.inject.Named;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

@Named
public class HealthCheckServiceImpl implements HealthCheckService {

    private static final Logger LOG = LoggerFactory.getLogger(HealthCheckServiceImpl.class);

    private final Set<HealthCheckServiceProxyImpl> registered = ConcurrentHashMap.newKeySet();

    @Override
    public HealthCheckServiceProxy register() {
        HealthCheckServiceProxyImpl proxy = new HealthCheckServiceProxyImpl();
        registered.add(proxy);
        return proxy;
    }

    @Override
    public boolean isHealthy() {
        for (HealthCheckServiceProxyImpl proxy : registered) {
            for (HealthCheckReport report : proxy.reports.values()) {
                if (report.getLevel() == Severity.BROKEN) {
                    return false;
                }
            }
        }
        return true;
    }

    private class HealthCheckServiceProxyImpl implements HealthCheckServiceProxy {
        private final Map<String, HealthCheckReport> reports = new ConcurrentHashMap<>();

        @Override
        public HealthCheckReport getDiagnosis(String issueName) {
            return reports.get(issueName);
        }

        @Override
        public void reportIssue(String issueName, String message, Severity severity) {
            LOG.info("HealthCheckService.reportIssue: {} reported by {}", issueName, System.identityHashCode(this));
            reports.put(issueName, new HealthCheckReport(message, severity));
        }

        @Override
        public Set<String> getReportIds() {
            return reports.keySet();
        }

        @Override
        public void resolveIssue(String issueName) {
            if (reports.remove(issueName) != null) {
                LOG.info("HealthCheckService.resolveIssue: {} resolved by {}", issueName, System.identityHashCode(this));
            }
        }

        @Override
        public Map<String, HealthCheckReport> getReports() {
            return reports;
        }

        @Override
        public void deregister() {
            registered.remove(this);
            reports.clear();
        }
    }
}
