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
import jakarta.xml.bind.JAXBElement;
import jakarta.xml.bind.JAXBException;
import org.openrepose.commons.config.parser.common.AbstractConfigurationObjectParser;
import org.openrepose.commons.config.resource.ConfigurationResource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.xml.sax.SAXException;

import javax.xml.validation.Schema;
import javax.xml.validation.SchemaFactory;
import java.io.IOException;
import java.io.InputStream;
import java.net.URL;

public class JaxbConfigurationParser<T> extends AbstractConfigurationObjectParser<T> {

    private static final Logger LOG = LoggerFactory.getLogger(JaxbConfigurationParser.class);
    private final JAXBContext context;
    private final URL schemaUrl;
    private Schema schema;

    public JaxbConfigurationParser(Class<T> configurationClass, JAXBContext jaxbContext, URL xsdStreamSource) {
        super(configurationClass);
        context = jaxbContext;
        schemaUrl = xsdStreamSource;
        if (schemaUrl == null) {
            LOG.warn("Creating a JAXB parser without a validation schema for {}", configurationClass);
        }
    }

    public JaxbConfigurationParser(Class<T> configurationClass, URL xsdStreamSource, ClassLoader loader) throws JAXBException {
        this(configurationClass, JAXBContext.newInstance(configurationClass.getPackage().getName(), loader), xsdStreamSource);
    }

    // Only the context and compiled schema are thread-safe. Each read gets its own parser.
    private synchronized Schema schema() throws SAXException {
        if (schema == null && schemaUrl != null) {
            SchemaFactory factory = SchemaFactory.newInstance("http://www.w3.org/XML/XMLSchema/v1.1");
            factory.setFeature("http://apache.org/xml/features/validation/cta-full-xpath-checking", true);
            schema = factory.newSchema(schemaUrl);
        }
        return schema;
    }

    protected InputStream openStream(ConfigurationResource resource) throws IOException {
        return resource.newInputStream();
    }

    @Override
    public T read(ConfigurationResource resource) {
        Object parsed;
        try (InputStream input = openStream(resource)) {
            UnmarshallerValidator validator = new UnmarshallerValidator(context);
            validator.setSchema(schema());
            parsed = validator.validateUnmarshal(input);
        } catch (Exception ex) {
            LOG.error("Failed to read configuration {}. Reason: {}", resource.name(), ex.getLocalizedMessage());
            ClassCastException failure = unexpectedType(null);
            failure.initCause(ex);
            throw failure;
        }

        Object value = parsed instanceof JAXBElement<?> element ? element.getValue() : parsed;
        if (!configurationClass().isInstance(value)) {
            throw unexpectedType(value);
        }
        return configurationClass().cast(value);
    }

    private ClassCastException unexpectedType(Object value) {
        return new ClassCastException("Parsed object from XML does not match the expected configuration class. "
                + "Expected: " + configurationClass().getCanonicalName() + "  -  "
                + "Actual: " + (value == null ? null : value.getClass().getCanonicalName()));
    }
}
