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
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.openrepose.commons.config.parser.jaxb.test.UnmarshallerValidatorTestImpl;
import org.openrepose.commons.config.resource.ConfigurationResource;
import org.openrepose.commons.config.resource.impl.ByteArrayConfigurationResource;
import org.xml.sax.SAXException;

import java.io.FileNotFoundException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.stream.IntStream;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.Assert.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public class JaxbConfigurationParserTest {

    @Rule
    public final TemporaryFolder directory = new TemporaryFolder();

    private static ConfigurationResource xml(String value) {
        return new ByteArrayConfigurationResource("test.xml", value.getBytes(UTF_8));
    }

    private static ConfigurationResource greeting(String name) {
        return xml("<element><hello>" + name + "</hello></element>");
    }

    @Test
    public void shouldReadConfigurationResource() throws Exception {
        var parser = new JaxbConfigurationParser<>(Element.class, JAXBContext.newInstance(Element.class), null);
        assertEquals("World", parser.read(greeting("World")).hello);
    }

    @Test
    public void shouldUnwrapAJaxbElementCreatedByThePackageFactory() throws Exception {
        var parser = new JaxbConfigurationParser<>(UnmarshallerValidatorTestImpl.class, null, getClass().getClassLoader());
        assertNotNull(parser.read(xml("<unmarshaller-test xmlns='http://docs.openrepose.org/repose/unmarshaller-test/v0.0' "
                + "unmarshaller-test-attribute='value'/>")));
    }

    @Test
    public void shouldReportTheActualClassForAMismatchedResource() throws Exception {
        var parser = new JaxbConfigurationParser<>(String.class, JAXBContext.newInstance(Element.class), null);
        var ex = assertThrows(ClassCastException.class, () -> parser.read(greeting("World")));
        assertTrue(ex.getMessage().contains("Expected: java.lang.String"));
        assertTrue(ex.getMessage().contains("Actual: " + Element.class.getName()));
    }

    @Test
    public void shouldPreserveTheMissingFileExceptionForConfigurationListeners() throws Exception {
        var parser = new JaxbConfigurationParser<>(Element.class, JAXBContext.newInstance(Element.class), null);
        ConfigurationResource missing = mock(ConfigurationResource.class);
        var cause = new FileNotFoundException("test.xml");
        when(missing.newInputStream()).thenThrow(cause);
        assertSame(cause, assertThrows(ClassCastException.class, () -> parser.read(missing)).getCause());
    }

    @Test
    public void shouldRejectInvalidDocumentsAndReuseTheSchemaAcrossConcurrentReads() throws Exception {
        Path schema = directory.newFile("test.xsd").toPath();
        Files.writeString(schema, """
                <xs:schema xmlns:xs="http://www.w3.org/2001/XMLSchema">
                    <xs:element name="element">
                        <xs:complexType>
                            <xs:sequence><xs:element name="hello" type="xs:string"/></xs:sequence>
                            <xs:assert test="hello != 'invalid'"/>
                        </xs:complexType>
                    </xs:element>
                </xs:schema>
                """);
        var context = JAXBContext.newInstance(Element.class);
        var url = schema.toUri().toURL();
        var parsers = List.of(new JaxbConfigurationParser<>(Element.class, context, url),
                new JaxbConfigurationParser<>(Element.class, context, url));
        for (var parser : parsers) {
            assertInvalidGreeting(parser);
        }
        Files.delete(schema);
        try (var workers = Executors.newFixedThreadPool(4)) {
            var reads = IntStream.range(0, 20)
                    .mapToObj(i -> workers.submit(() -> {
                        var parser = parsers.get(i % parsers.size());
                        if (i % 5 == 0) {
                            assertInvalidGreeting(parser);
                        }
                        return parser.read(greeting("reader-" + i)).hello;
                    }))
                    .toList();
            for (int i = 0; i < reads.size(); i++) {
                assertEquals("reader-" + i, reads.get(i).get());
            }
        }
    }

    private static void assertInvalidGreeting(JaxbConfigurationParser<Element> parser) {
        var failure = assertThrows(ClassCastException.class, () -> parser.read(greeting("invalid")));
        assertTrue(failure.getCause() instanceof SAXException);
    }
}
