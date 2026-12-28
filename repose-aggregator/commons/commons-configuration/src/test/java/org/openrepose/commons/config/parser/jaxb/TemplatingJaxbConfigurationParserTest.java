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
package org.openrepose.commons.config.parser.jaxb;

import jakarta.xml.bind.JAXBContext;
import jakarta.xml.bind.JAXBException;
import org.junit.Before;
import org.junit.Test;
import org.openrepose.commons.config.resource.ConfigurationResource;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.Assert.*;
import static org.junit.Assume.assumeTrue;
import static org.mockito.Mockito.*;

public class TemplatingJaxbConfigurationParserTest {

    private final ConfigurationResource resource = mock(ConfigurationResource.class);
    private TemplatingJaxbConfigurationParser<Element> parser;

    @Before
    public void setUp() throws JAXBException {
        parser = new TemplatingJaxbConfigurationParser<>(Element.class, JAXBContext.newInstance(Element.class), null);
    }

    private InputStream template(String expression) throws IOException {
        String xml = "<element><hello>Hello " + expression + "!</hello></element>";
        InputStream input = spy(new ByteArrayInputStream(xml.getBytes(UTF_8)));
        when(resource.newInputStream()).thenReturn(input);
        return input;
    }

    @Test
    public void shouldTemplateEnvironmentVariableInConfigurationResource() throws IOException {
        assumeTrue("World".equals(System.getenv("TEST_USER")));
        InputStream input = template("{$(TEST_USER)$}");
        assertEquals("Hello World!", parser.read(resource).hello);
        verify(input).close();
    }

    @Test
    public void shouldRemoveTemplateCommentAndPreserveUtf8() throws IOException {
        template("世界{!COMMENT!}");
        assertEquals("Hello 世界!", parser.read(resource).hello);
    }

    @Test
    public void shouldCloseTheResourceEvenWhenTheTemplateFails() throws IOException {
        assumeTrue(System.getenv("NOT_A_VAR") == null);
        InputStream input = template("{$(NOT_A_VAR)$}");
        var ex = assertThrows(ClassCastException.class, () -> parser.read(resource));
        assertNotNull(ex.getCause());
        verify(input).close();
    }
}
