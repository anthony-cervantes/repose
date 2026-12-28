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
package org.openrepose.filters.headernormalization.config

import java.net.URL

import org.junit.runner.RunWith
import org.openrepose.commons.test.ConfigurationTest
import org.scalatestplus.junit.JUnitRunner
import org.xml.sax.SAXParseException

@RunWith(classOf[JUnitRunner])
class HeaderNormalizationConfigurationSchemaTest extends ConfigurationTest {
  override val schema: URL = getClass.getResource("/META-INF/schema/config/header-normalization-configuration.xsd")
  override val exampleConfig: URL = getClass.getResource("/META-INF/schema/examples/header-normalization.cfg.xml")
  override val jaxbContextPath: String = classOf[ObjectFactory].getPackage.getName

  private def validate(body: String): Unit = {
    validator.validateConfigString(
      s"""<header-normalization xmlns="http://docs.openrepose.org/repose/header-normalization/v1.0">
         |    $body
         |</header-normalization>""".stripMargin)
  }

  private def reject(body: String, message: String): Unit =
    intercept[SAXParseException](validate(body)).getLocalizedMessage should include(message)

  private def headerList(name: String): String =
    s"""<$name><header id="X-Some-Header"/></$name>"""

  private val directions = Seq("request", "response")
  private val lists = Seq("whitelist", "blacklist")

  describe("request and response rules") {
    directions.foreach { direction =>
      def target(rules: String) = s"<target><$direction>$rules</$direction></target>"

      lists.foreach { name =>
        val list = headerList(name)

        it(s"accepts a $direction $name") {
          validate(target(list))
        }

        it(s"accepts the deprecated list id on a $direction $name") {
          validate(target(s"""<$name id="SomeList"><header id="X-Some-Header"/></$name>"""))
        }

        it(s"requires a header id in a $direction $name") {
          reject(target(s"<$name><header/></$name>"), "Attribute 'id'")
        }

        it(s"rejects two $direction $name lists") {
          reject(target(list + list), "Invalid content")
        }
      }

      it(s"rejects a $direction whitelist and blacklist together") {
        reject(target(lists.map(headerList).mkString), "Invalid content")
      }

      it(s"accepts an empty $direction as a no-op") {
        validate(target(""))
      }
    }

    it("accepts independent request and response rules") {
      validate(s"""<target>
                  |    <request>${headerList("whitelist")}</request>
                  |    <response>${headerList("blacklist")}</response>
                  |</target>""".stripMargin)
    }
  }

  describe("legacy request rules") {
    def wrapped(rules: String) = s"<header-filters><target>$rules</target></header-filters>"

    it("accepts targets within header-filters") {
      validate(wrapped(""))
    }

    it("rejects simultaneous wrapped and top-level targets") {
      reject(wrapped("") + "<target/>", "Cannot define the deprecated header-filters")
    }

    lists.foreach { name =>
      val list = headerList(name)
      it(s"accepts multiple legacy $name lists") {
        validate(wrapped(list + list))
      }

      it(s"accepts an id on a legacy $name") {
        validate(wrapped(s"""<$name id="SomeList"><header id="X-Some-Header"/></$name>"""))
      }

      directions.foreach { direction =>
        it(s"rejects a legacy $name alongside $direction rules") {
          reject(wrapped(s"$list<$direction>$list</$direction>"),
            s"Cannot define the deprecated $name at this level along side the new $direction")
        }
      }
    }

    it("rejects a legacy whitelist and blacklist together") {
      reject(wrapped(lists.map(headerList).mkString), "Invalid content")
    }
  }
}
