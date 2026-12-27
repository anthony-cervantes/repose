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
package features.filters.uristripper

import groovy.xml.MarkupBuilder
import groovy.xml.XmlSlurper
import org.openrepose.commons.utils.http.media.MimeType

abstract class UriStripperXmlSpec extends UriStripperSpec {
    protected static final String tenantId = '138974928'
    protected static final Map xmlHeaders = ['Content-Type': MimeType.APPLICATION_XML.toString()]
    protected final XmlSlurper xmlSlurper = new XmlSlurper()

    protected static String simpleXmlWithLink(String bodyLink) {
        def stringWriter = new StringWriter()
        def xmlBuilder = new MarkupBuilder(stringWriter)

        xmlBuilder.setDoubleQuotes(true)
        xmlBuilder.mkp.xmlDeclaration(version: "1.0", encoding: "UTF-8")
        xmlBuilder.bookstore {
            book(category: bodyLink) {
                title lang: 'en', 'Everyday French'
                author 'Some person'
                year 2001
                price 20.00
                link bodyLink
            }
        }

        stringWriter.toString()
    }

    protected static String xmlWithMultipleBooks(String bodyLink) {
        def stringWriter = new StringWriter()
        def xmlBuilder = new MarkupBuilder(stringWriter)

        xmlBuilder.setDoubleQuotes(true)
        xmlBuilder.mkp.xmlDeclaration(version: "1.0", encoding: "UTF-8")
        xmlBuilder.bookstore {
            book(category: 'BAKING') {
                title lang: 'en', 'Everyday French'
                author 'Some person'
                year 2001
                price 20.00
                link bodyLink
            }
            book(category: 'FLIGHT') {
                title lang: 'en', 'Flying Airplanes'
                author 'That other person'
                year 2004
                price 39.99
                link bodyLink
            }
            book(category: 'FLIGHT') {
                title lang: 'en', 'Sick Tricks for Planes'
                author 'Ed'
                author 'Edd'
                author 'Eddy'
                year 2000
                price 59.95
                link bodyLink
            }
            book(category: 'FLIGHT') {
                title lang: 'en', 'Flying More Airplanes'
                author 'That other person'
                year 2006
                price 39.99
                link lang: 'en', bodyLink
            }
        }

        stringWriter.toString()
    }
}
