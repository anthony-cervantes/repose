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

import java.nio.channels.FileChannel
import java.nio.channels.OverlappingFileLockException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption

class PortFinder implements Closeable {
    private final FileChannel reservations
    private final int startPort
    private final int maxPort
    private final int blockSize
    private int scanned

    static PortFinder getInstance() {
        TestProperties.portFinder
    }

    @PackageScope
    PortFinder(Path root, int startPort, int maxPort, int blockSize) {
        if (startPort < 1 || maxPort > 65535 || startPort > maxPort || blockSize < 1 || blockSize > 65535) {
            throw new IllegalArgumentException('Invalid test port range or block size')
        }
        this.startPort = startPort
        this.maxPort = maxPort
        this.blockSize = blockSize
        Path file = Files.createDirectories(root).resolve('repose-test-ports.lock')
        reservations = FileChannel.open(file, StandardOpenOption.CREATE, StandardOpenOption.WRITE)
    }

    synchronized int getNextOpenPort() {
        while (scanned <= maxPort - startPort) {
            int candidate = startPort + scanned
            if (scanned % blockSize == 0 && !reserve(candidate)) {
                scanned += blockSize
                continue
            }
            scanned++
            try {
                new ServerSocket(candidate).close()
                return candidate
            } catch (IOException ignored) {
                // A service outside the test suite is using this port.
            }
        }
        throw new SocketException('Ran out of ports')
    }

    // Keep the block locked for the worker's lifetime, including the gap
    // between probing a port and starting the child JVM that binds it.
    private boolean reserve(int first) {
        try {
            reservations.tryLock(first, Math.min(blockSize, maxPort - first + 1), false) != null
        } catch (OverlappingFileLockException ignored) {
            false // Another finder in this JVM already owns the block.
        }
    }

    @Override
    void close() {
        reservations.close()
    }
}
