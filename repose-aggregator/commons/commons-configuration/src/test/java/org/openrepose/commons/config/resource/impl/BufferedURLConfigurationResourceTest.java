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
package org.openrepose.commons.config.resource.impl;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.Assert.*;

public class BufferedURLConfigurationResourceTest {

    @Rule
    public final TemporaryFolder directory = new TemporaryFolder();
    private Path file;
    private BufferedURLConfigurationResource resource;

    @Before
    public void setUp() throws IOException {
        file = directory.newFile().toPath();
        resource = new BufferedURLConfigurationResource(file.toUri().toURL());
    }

    @Test
    public void shouldReturnName() throws IOException {
        assertEquals(file.toUri().toURL().toString(), resource.name());
    }

    @Test
    public void shouldRecognizeTheInitialReadAndChangesToAnEmptyFile() throws IOException {
        assertTrue(resource.updated());
        assertFalse(resource.updated());
        Files.write(file, new byte[]{(byte) 0xff});
        assertTrue(resource.updated());
        assertEquals(255, resource.newInputStream().read());
        Files.write(file, new byte[0]);
        assertTrue(resource.updated());
        assertEquals(-1, resource.newInputStream().read());
        assertFalse(resource.updated());
    }

    @Test
    public void shouldKeepReadersIndependentAcrossSameSizeUpdates() throws IOException {
        Files.write(file, new byte[]{1, 2, 3});
        try (InputStream first = resource.newInputStream()) {
            assertEquals(1, first.read());
            assertFalse(resource.updated());
            Files.write(file, new byte[]{1, 4, 3});
            assertArrayEquals(new byte[]{1, 2, 3}, resource.newInputStream().readAllBytes());
            assertTrue(resource.updated());
            assertArrayEquals(new byte[]{1, 4, 3}, resource.newInputStream().readAllBytes());
            assertArrayEquals(new byte[]{2, 3}, first.readAllBytes());
        }
    }

    @Test
    public void shouldKeepTheLastSnapshotOnFailureAndRetryOnTheNextUpdate() throws IOException {
        Files.writeString(file, "old");
        assertTrue(resource.updated());
        Files.delete(file);
        assertThrows(IOException.class, resource::updated);
        assertArrayEquals(new byte[]{'o', 'l', 'd'}, resource.newInputStream().readAllBytes());
        Files.writeString(file, "new");
        assertTrue(resource.updated());
        assertArrayEquals(new byte[]{'n', 'e', 'w'}, resource.newInputStream().readAllBytes());
    }
}
