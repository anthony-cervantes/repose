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
package org.openrepose.commons.config.parser.properties;

import org.junit.Test;
import org.openrepose.commons.config.resource.ConfigurationResource;
import org.openrepose.commons.config.resource.ResourceResolutionException;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Properties;

import static java.nio.charset.StandardCharsets.ISO_8859_1;
import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

public class PropertiesFileConfigurationParserTest {

    private final PropertiesFileConfigurationParser parser = new PropertiesFileConfigurationParser();
    private final ConfigurationResource resource = mock(ConfigurationResource.class);

    @Test
    public void shouldReadAndCloseThePropertiesFile() throws IOException {
        InputStream input = spy(new ByteArrayInputStream("key=value\nkey2=some other value".getBytes(ISO_8859_1)));
        when(resource.newInputStream()).thenReturn(input);
        Properties actual = parser.read(resource);
        assertEquals("value", actual.getProperty("key"));
        assertEquals("some other value", actual.getProperty("key2"));
        verify(input).close();
    }

    @Test
    public void shouldRetainTheCauseOfAnUnreadableFile() throws IOException {
        IOException cause = new IOException("missing");
        when(resource.newInputStream()).thenThrow(cause);
        assertSame(cause, assertThrows(ResourceResolutionException.class, () -> parser.read(resource)).getCause());
    }
}
