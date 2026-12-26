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

package org.openrepose.filters.openstackidentityv3.config

import java.net.URL

import org.junit.runner.RunWith
import org.openrepose.commons.test.ConfigurationTest
import org.scalatestplus.junit.JUnitRunner
import org.xml.sax.SAXParseException

@RunWith(classOf[JUnitRunner])
class OpenStackIdentityV3SchemaTest extends ConfigurationTest {
  override val schema: URL = getClass.getResource("/META-INF/schema/config/openstack-identity-v3.xsd")
  override val exampleConfig: URL = getClass.getResource("/META-INF/schema/examples/openstack-identity-v3.cfg.xml")
  override val jaxbContextPath: String = classOf[ObjectFactory].getPackage.getName
  private def validate(body: String): Unit = {
    validator.validateConfigString(
      s"""<openstack-identity-v3 xmlns="http://docs.openrepose.org/repose/openstack-identity-v3/v1.0"
         |                       connection-pool-id="identity-v3-pool">
         |    <openstack-identity-service username="admin_username" password="admin_password"
         |                                uri="http://identity.example.com"/>
         |    $body
         |</openstack-identity-v3>""".stripMargin)
  }

  describe("pre-authorized roles") {
    val legacy = "<roles-which-bypass-project-id-check><role>Role</role></roles-which-bypass-project-id-check>"
    val current = "<pre-authorized-roles><role>Role</role></pre-authorized-roles>"

    it("accepts roles-which-bypass-project-id-check") {
      validate(legacy)
    }

    it("accepts pre-authorized-roles") {
      validate(current)
    }

    it("rejects simultaneous old and new role lists") {
      intercept[SAXParseException](validate(legacy + current)).getLocalizedMessage should
        include("Cannot define the deprecated roles-which-bypass-project-id-check and pre-authorized-roles")
    }
  }

  describe("cache timeouts") {
    Seq("token" -> "group", "group" -> "token").foreach { case (name, other) =>
      it(s"accepts a $name attribute") {
        validate(s"""<cache><timeouts $name="300"/></cache>""")
      }

      it(s"accepts a legacy $name element") {
        validate(s"<cache><timeouts><$name>300</$name></timeouts></cache>")
      }

      it(s"accepts a $name attribute and a legacy $other element") {
        validate(s"""<cache><timeouts $name="300"><$other>600</$other></timeouts></cache>""")
      }

      it(s"rejects duplicate $name settings") {
        intercept[SAXParseException] {
          validate(s"""<cache><timeouts $name="300"><$name>600</$name></timeouts></cache>""")
        }.getLocalizedMessage should include(s"Cannot define both a deprecated $name element and the new $name attribute")
      }

      it(s"rejects a negative $name timeout in either format") {
        intercept[SAXParseException](validate(s"""<cache><timeouts $name="-1"/></cache>"""))
        intercept[SAXParseException](validate(s"<cache><timeouts><$name>-1</$name></timeouts></cache>"))
      }
    }
  }
}
