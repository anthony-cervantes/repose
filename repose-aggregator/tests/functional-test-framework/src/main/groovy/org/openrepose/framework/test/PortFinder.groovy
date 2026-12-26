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

package org.openrepose.framework.test

import groovy.transform.PackageScope

@Singleton(strict = false)
class PortFinder {
    @PackageScope
    PortFinder() {}

    int startPort = 10000
    int maxPort = 65535
    long workerOffset
    private int scanned

    synchronized int getNextOpenPort() {
        // Gradle worker IDs grow across builds. Start inside the configured
        // range, wrapping once so each port is considered at most once.
        int count = maxPort - startPort + 1
        while (scanned < count) {
            int candidate = startPort + Math.floorMod(workerOffset + scanned++, count)
            try {
                // Test binding locally without connecting to an unrelated service.
                new ServerSocket(candidate).close()
                return candidate
            } catch (IOException ignored) {
                // Another service is using this port.
            }
        }
        throw new SocketException('Ran out of ports')
    }
}
