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

import org.w3c.dom.Document;
import org.xml.sax.SAXException;

import jakarta.xml.bind.JAXBContext;
import jakarta.xml.bind.JAXBException;
import jakarta.xml.bind.Unmarshaller;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import javax.xml.transform.dom.DOMSource;
import javax.xml.validation.Schema;
import java.io.IOException;
import java.io.InputStream;

/** Validate the DOM separately because JAXB cannot process all XSD 1.1 constraints. */
public class UnmarshallerValidator {

    // XPath2 1.2.0 shares an unsynchronized result pool even across separate XSD 1.1 schemas.
    private static final Object VALIDATION_LOCK = new Object();

    private final Unmarshaller unmarshaller;
    private final DocumentBuilder builder;
    private Schema schema;

    public UnmarshallerValidator(JAXBContext context) throws JAXBException, ParserConfigurationException {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);
        builder = factory.newDocumentBuilder();
        unmarshaller = context.createUnmarshaller();
    }

    public void setSchema(Schema schema) {
        this.schema = schema;
    }

    public DOMSource validate(Document document) throws IOException, SAXException {
        DOMSource source = new DOMSource(document);
        if (schema != null) {
            synchronized (VALIDATION_LOCK) {
                schema.newValidator().validate(source);
            }
        }
        return source;
    }

    public Object validateUnmarshal(InputStream input) throws JAXBException, IOException, SAXException {
        Document document;
        try {
            document = builder.parse(input);
        } finally {
            builder.reset();
        }
        return unmarshaller.unmarshal(validate(document));
    }
}
