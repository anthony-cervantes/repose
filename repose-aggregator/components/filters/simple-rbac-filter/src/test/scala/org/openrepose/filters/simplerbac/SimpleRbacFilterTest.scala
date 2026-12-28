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
package org.openrepose.filters.simplerbac

import java.io.{ByteArrayInputStream, File, IOException, InputStream}
import java.net.URL
import java.nio.file.Files

import jakarta.servlet.http.HttpServletResponse.{SC_FORBIDDEN, SC_METHOD_NOT_ALLOWED, SC_NOT_FOUND, SC_OK, SC_SERVICE_UNAVAILABLE}
import org.apache.logging.log4j.LogManager
import org.apache.logging.log4j.core.LoggerContext
import org.apache.logging.log4j.core.test.appender.ListAppender
import org.junit.runner.RunWith
import org.mockito.{ArgumentCaptor, ArgumentMatchers => MockitoMatchers, Mockito}
import org.openrepose.commons.config.resource.{ConfigurationResource, ConfigurationResourceResolver}
import org.openrepose.core.services.config.ConfigurationService
import org.openrepose.filters.simplerbac.config.{DelegatingType, ResourcesType, SimpleRbacConfig}
import org.scalatest.BeforeAndAfterAll
import org.scalatest.funspec.AnyFunSpec
import org.scalatest.matchers.should.Matchers
import org.scalatestplus.junit.JUnitRunner
import org.scalatestplus.mockito.MockitoSugar
import org.springframework.mock.web.{MockFilterChain, MockFilterConfig, MockHttpServletRequest, MockHttpServletResponse}

import scala.collection.mutable
import scala.jdk.CollectionConverters._

@RunWith(classOf[JUnitRunner])
class SimpleRbacFilterTest extends AnyFunSpec with BeforeAndAfterAll with Matchers with MockitoSugar {
  private val policy =
    """/path/to/this  get       role1,role2,role3,role4
      |/path/to/this  PUT       role1,role2,role3
      |/path/to/this  POST      role1,role2
      |/path/to/this  DELETE    role1
      |/path/to/that  GET,put   any
      |/path/to/that  ALL       role1""".stripMargin
  private val methods = List("GET", "PUT", "POST", "DELETE")

  private def newFilter(service: ConfigurationService = mock[ConfigurationService]): SimpleRbacFilter =
    new SimpleRbacFilter(service, new File("./build").getAbsolutePath)

  private def config(rules: String = policy): SimpleRbacConfig = {
    val settings = new SimpleRbacConfig
    val resources = new ResourcesType
    resources.setValue(rules)
    settings.setResources(resources)
    settings
  }

  private def checkUpdate(settings: SimpleRbacConfig, service: ConfigurationService = mock[ConfigurationService])
                         (check: SimpleRbacFilter => Unit): Unit = {
    val filter = newFilter(service)
    try {
      filter.configuration shouldBe null
      filter.isInitialized shouldBe false
      filter.configurationUpdated(settings)
      filter.isInitialized shouldBe true
      filter.configuration shouldBe settings
      check(filter)
    } finally filter.destroy()
  }

  // Compile each read-only policy once. Requests, responses and chains stay local to a single test.
  private case class Policy(rules: String, masked: Boolean, coverage: Boolean)
  private val policies = mutable.Map.empty[Policy, SimpleRbacFilter]

  private def configured(rules: String = policy, masked: Boolean = false, coverage: Boolean = false): SimpleRbacFilter =
    policies.getOrElseUpdate(Policy(rules, masked, coverage), {
      val filter = newFilter()
      val settings = config(rules)
      settings.setMaskRaxRoles403(masked)
      settings.setEnableApiCoverage(coverage)
      filter.configurationUpdated(settings)
      filter.isInitialized shouldBe true
      filter
    })

  override protected def afterAll(): Unit = {
    try policies.values.foreach(_.destroy())
    finally super.afterAll()
  }

  private def checkRequest(filter: SimpleRbacFilter, method: String, path: String, expected: Int, roles: String*): Unit = {
    val request = new MockHttpServletRequest(method, path)
    roles.foreach(request.addHeader(filter.configuration.getRolesHeaderName, _))
    val response = new MockHttpServletResponse
    val chain = new MockFilterChain
    filter.doFilter(request, response, chain)
    response.getStatus shouldBe expected
    (chain.getRequest != null) shouldBe (expected == SC_OK)
  }

  private def checkLog(fragment: String, count: Int)(action: => Unit): Unit = {
    val ctx = LogManager.getContext(false).asInstanceOf[LoggerContext]
    val appender = ctx.getConfiguration.getAppender("List0").asInstanceOf[ListAppender].clear
    action
    appender.getEvents.asScala.count(_.getMessage.getFormattedMessage.contains(fragment)) shouldBe count
  }

  private def resultShould(status: Int): String = if (status == SC_OK) "should" else "should not"

  describe("reading an external RBAC policy") {
    it("closes the resource after reading the rules") {
      val input = Mockito.spy(new ByteArrayInputStream("/one GET role1\r\n/two PUT role2".getBytes))
      newFilter().readResource(input) shouldBe Some("/one GET role1\n/two PUT role2")
      Mockito.verify(input).close()
    }

    it("closes an unreadable resource and leaves the policy unset") {
      val input = mock[InputStream]
      Mockito.when(input.read(MockitoMatchers.any[Array[Byte]](), MockitoMatchers.anyInt(), MockitoMatchers.anyInt()))
        .thenThrow(new IOException("unreadable policy"))
      newFilter().readResource(input) shouldBe None
      Mockito.verify(input).close()
    }
  }

  describe("when the configuration is updated") {
    it("should have a default Delegation Type") {
      checkUpdate(config())(_.configuration.getDelegating shouldBe null)
    }

    it("should have a default Delegation Quality") {
      val settings = config()
      settings.setDelegating(new DelegatingType)
      checkUpdate(settings)(_.configuration.getDelegating.getQuality shouldBe 0.3)
    }

    it("should have a default Roles Header Name") {
      checkUpdate(config())(_.configuration.getRolesHeaderName shouldBe "X-ROLES")
    }

    it("should have a default Enable Masking 403's") {
      checkUpdate(config())(_.configuration.isMaskRaxRoles403 shouldBe false)
    }

    it("should set the current configuration on the filter with the defaults initially and flag that it is initialized") {
      val settings = config("/path/to/good ALL ANY")
      val delegating = new DelegatingType
      delegating.setQuality(1.0d)
      settings.setDelegating(delegating)
      settings.setRolesHeaderName("NEW-HEADER-NAME")
      settings.setMaskRaxRoles403(true)
      checkUpdate(settings) { filter =>
        filter.configuration.getDelegating.getQuality shouldBe 1.0d
        filter.configuration.getRolesHeaderName shouldBe "NEW-HEADER-NAME"
        filter.configuration.isMaskRaxRoles403 shouldBe true
      }
    }

    it("writes the configured WADL and validation graph") {
      val dir = Files.createTempDirectory("simple-rbac")
      val wadl = dir.resolve("policy.wadl")
      val dot = dir.resolve("policy.dot")
      try {
        val settings = config()
        settings.setWadlOutput(wadl.toString)
        settings.setDotOutput(dot.toString)
        checkUpdate(settings) { filter =>
          checkRequest(filter, "GET", "/path/to/this", SC_OK, "role1")
          Files.readString(wadl) should include ("path/to/this")
          Files.readString(dot) should include ("digraph Checker")
        }
      } finally {
        Files.deleteIfExists(wadl)
        Files.deleteIfExists(dot)
        Files.deleteIfExists(dir)
      }
    }
  }

  describe("when initializing the filter") {
    List("default" -> "simple-rbac.cfg.xml", "given" -> "another-name.cfg.xml").foreach { case (label, name) =>
      it(s"should initialize the configuration to the $label configuration") {
        val service = mock[ConfigurationService]
        val filter = newFilter(service)
        val init = new MockFilterConfig("SimpleRbacFilter")
        if (label == "given") init.addInitParameter("filter-config", name)
        val schema = ArgumentCaptor.forClass(classOf[URL])
        filter.configuration shouldBe null
        filter.isInitialized shouldBe false
        try {
          filter.init(init)
          Mockito.verify(service).subscribeTo(MockitoMatchers.eq("SimpleRbacFilter"), MockitoMatchers.eq(name),
            schema.capture(), MockitoMatchers.eq(filter), MockitoMatchers.eq(classOf[SimpleRbacConfig]))
          schema.getValue.toString should endWith ("/META-INF/schema/config/simple-rbac.xsd")
        } finally filter.destroy()
      }
    }
  }

  describe("when destroying the filter") {
    it("should unregister the configuration from the configuration service") {
      val service = mock[ConfigurationService]
      val filter = newFilter(service)
      val init = new MockFilterConfig("SimpleRbacFilter")
      init.addInitParameter("filter-config", "another-name.cfg.xml")
      filter.init(init)
      filter.destroy()
      Mockito.verify(service).unsubscribeFrom("another-name.cfg.xml", filter)
    }

    it("retires the active validator and rejects requests until a policy is available") {
      val filter = newFilter()
      try {
        filter.configurationUpdated(config("/one GET role1"))
        checkRequest(filter, "GET", "/one", SC_OK, "role1")
        filter.configurationUpdated(config("/two GET role2"))
        checkRequest(filter, "GET", "/one", SC_NOT_FOUND, "role1")
        checkRequest(filter, "GET", "/two", SC_OK, "role2")
      } finally filter.destroy()
      filter.isInitialized shouldBe false
      filter.validator shouldBe null
      checkRequest(filter, "GET", "/two", SC_SERVICE_UNAVAILABLE)
    }
  }

  describe("when the configured resources list has a bad line") {
    it("should log the bad line") {
      checkLog("Malformed RBAC Resource: ", 1) {
        checkUpdate(config("/path/to/good ALL ANY\n/path/to/bad ALL")) { filter =>
          checkRequest(filter, "GET", "/path/to/good", SC_OK)
        }
      }
    }
  }

  describe("when the configured resources are in a file") {
    it("should load the file") {
      val name = "/rbac/test.rbac"
      val service = mock[ConfigurationService]
      val resolver = mock[ConfigurationResourceResolver]
      val resource = mock[ConfigurationResource]
      Mockito.when(resource.newInputStream).thenReturn(getClass.getResourceAsStream(name))
      Mockito.when(resolver.resolve(name)).thenReturn(resource)
      Mockito.when(service.getResourceResolver).thenReturn(resolver)
      val settings = config(null)
      settings.getResources.setHref(name)
      checkLog("Malformed RBAC Resource: /path/to/file", 1) {
        checkUpdate(settings, service) { filter =>
          checkRequest(filter, "GET", "/path/to/this", SC_OK, "role1")
        }
      }
    }
  }

  List(false, true).foreach { enabled =>
    val verb = if (enabled) "enables" else "disables"
    val expected = if (enabled) "should" else "should not"
    describe(s"when the configuration $verb API Coverage") {
      methods.foreach { method =>
        it(s"$expected log the API Checker when enabled path when using HTTP method $method.") {
          val filter = configured(coverage = enabled)
          checkLog("""{"steps":["S0","""", if (enabled) 1 else 0) {
            checkRequest(filter, method, "/path/to/bad", SC_NOT_FOUND, "role1")
          }
        }
      }
    }
  }

  describe("when attempting to access a resource that is not in the list") {
    methods.foreach { method =>
      it(s"should not allow the request to the resource when using HTTP method $method.") {
        checkRequest(configured(), method, "/path/to/bad", SC_NOT_FOUND, "role1")
      }
    }
  }

  List(false, true).foreach { masked =>
    val mode = if (masked) "with" else "without"
    describe(s"Simple RBAC $mode masked roles") {
      def access(resource: String, roles: List[String], allowed: Set[String], denied: Int = SC_METHOD_NOT_ALLOWED): Unit = {
        val description = roles match {
          case Nil => "no roles"
          case role :: Nil => s"role $role"
          case _ => "the roles " + roles.mkString(" and ")
        }
        methods.foreach { method =>
          val status = if (allowed(method)) SC_OK else if (masked) denied else SC_FORBIDDEN
          it(s"${resultShould(status)} allow the request to $resource resource when using HTTP method $method and having $description.") {
            checkRequest(configured(masked = masked), method, s"/path/to/${resource.toLowerCase(java.util.Locale.ROOT)}", status, roles*)
          }
        }
      }

      val all = methods.toSet
      val readAndPut = Set("GET", "PUT")
      access("THIS", List("role1"), all)
      access("THIS", List("role2"), all - "DELETE")
      access("THIS", List("role3"), readAndPut)
      access("THIS", List("role4"), Set("GET"))
      access("THIS", List("role5"), Set.empty, SC_NOT_FOUND)
      access("THAT", List("role1"), all)
      access("THAT", List("role2"), readAndPut)
      access("THAT", Nil, readAndPut)
      access("THIS", List("role1, roleA", "role5, roleB"), all)
      access("THIS", List("role4, roleA", "role5, roleB"), Set("GET"))
    }
  }

  List("/path/to/some/sub" -> SC_OK, "/path/to-some/sub" -> SC_METHOD_NOT_ALLOWED).foreach { case (path, result) =>
    it(s"${resultShould(result)} allow the request to PARAM resource $path.") {
      val rules = "/path/to/good ALL ANY\n/path/{param1}/{param2}/sub GET ANY"
      checkRequest(configured(rules), "GET", path, result)
    }
  }

  List("role1 wsp", "role2 wsp", "role3 wsp", "role1", "role2", "role3", "wsp").foreach { role =>
    val status = if (role.endsWith(" wsp")) SC_OK else SC_FORBIDDEN
    it(s"${resultShould(status)} allow the request to resource /path/to/space with role $role.") {
      val filter = configured("/path/to/space GET role1 wsp , role2 wsp,role3 wsp")
      checkRequest(filter, "GET", "/path/to/space", status, role)
    }
  }
}
