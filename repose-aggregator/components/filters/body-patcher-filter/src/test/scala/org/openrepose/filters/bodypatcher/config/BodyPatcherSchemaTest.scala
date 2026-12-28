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
package org.openrepose.filters.bodypatcher.config

import java.net.URL

import org.junit.runner.RunWith
import org.openrepose.commons.test.ConfigurationTest
import org.scalatestplus.junit.JUnitRunner
import org.xml.sax.SAXParseException

@RunWith(classOf[JUnitRunner])
class BodyPatcherSchemaTest extends ConfigurationTest {
  override val schema: URL = getClass.getResource("/META-INF/schema/config/body-patcher.xsd")
  override val exampleConfig: URL = getClass.getResource("/META-INF/schema/examples/body-patcher.cfg.xml")
  override val jaxbContextPath: String = classOf[ObjectFactory].getPackage.getName

  private val json = """<json>[{"op":"replace","path":"/a","value":6}]</json>"""
  private val request = s"<request>$json</request>"
  private val response = s"<response>$json</response>"

  private def validate(change: String): Unit = {
    validator.validateConfigString(
      s"""<body-patcher xmlns="http://docs.openrepose.org/repose/bodypatcher/v1.0">
         |  <change>$change</change>
         |</body-patcher>""".stripMargin)
  }

  describe("change") {
    it("should require at least request or response") {
      val exception = intercept[SAXParseException] {
        validate("")
      }
      exception.getLocalizedMessage should include ("You must specify request and/or response behavior")
    }

    it("should allow both request and response") {
      validate(request + response)
    }

    it("should allow just request") {
      validate(request)
    }

    it("should allow just response") {
      validate(response)
    }
  }

  for (side <- Seq("request", "response")) {
    describe(side) {
      it("should require a JSON patch") {
        intercept[SAXParseException](validate(s"<$side/>"))
      }

      it("should accept a single JSON patch") {
        validate(s"<$side>$json</$side>")
      }

      it("should reject duplicate JSON patches") {
        intercept[SAXParseException](validate(s"<$side>$json$json</$side>"))
      }

      it("should reject XML patches, including alongside JSON") {
        intercept[SAXParseException](validate(s"<$side><xml/></$side>"))
        intercept[SAXParseException](validate(s"<$side>$json<xml/></$side>"))
      }
    }
  }
}
