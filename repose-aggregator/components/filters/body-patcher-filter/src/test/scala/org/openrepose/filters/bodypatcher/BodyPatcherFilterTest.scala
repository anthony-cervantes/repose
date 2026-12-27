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
package org.openrepose.filters.bodypatcher

import java.nio.charset.StandardCharsets.UTF_8
import org.scalatest.funspec.{AnyFunSpec => FunSpec}
import org.scalatest.matchers.should.Matchers
import jakarta.servlet.{FilterChain, FilterConfig}

import org.hamcrest.Matchers.{endsWith, hasProperty}
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.{any, eq => eql}
import org.mockito.Mockito._
import org.openrepose.commons.config.manager.UpdateListener
import org.openrepose.core.services.config.ConfigurationService
import org.openrepose.filters.bodypatcher.BodyPatcherFilter._
import org.openrepose.filters.bodypatcher.config.{BodyPatcherConfig, ChangeDetails, Patch}
import org.scalatestplus.junit.JUnitRunner
import org.scalatestplus.mockito.MockitoSugar
import org.scalatest.{BeforeAndAfter}
import org.springframework.mock.web.{MockFilterChain, MockHttpServletRequest, MockHttpServletResponse}
import play.api.libs.json.{JsValue, Json => PJson}

@RunWith(classOf[JUnitRunner])
class BodyPatcherFilterTest
  extends FunSpec
    with Matchers
    with MockitoSugar
    with BeforeAndAfter {

  var filter: BodyPatcherFilter = _
  var configurationService: ConfigurationService = _

  before {
    configurationService = mock[ConfigurationService]
    filter = new BodyPatcherFilter(configurationService)
    filter.configurationUpdated(basicConfig)
  }

  describe("init method") {
    it("should have the correct default config and schema") {
      filter.init(mock[FilterConfig])

      verify(configurationService).subscribeTo(any[String](), eql("body-patcher.cfg.xml"),
        org.mockito.hamcrest.MockitoHamcrest.argThat(hasProperty("path", endsWith("/META-INF/schema/config/body-patcher.xsd"))),
        any(classOf[UpdateListener[BodyPatcherConfig]]), any(classOf[Class[BodyPatcherConfig]]))
    }
  }

  describe("filterPathChanges method") {
    it("should select the correct changes based on path regex") {
      val request = basicRequest("/bars", "")

      val changes: List[ChangeDetails] = filter.filterPathChanges(request)

      changes should contain allOf (allChange, barChange)
      changes.length shouldBe 2
    }
  }

  describe("filterRequestChanges method") {
    it("should select those patches that apply to the request") {
      val patches: List[Patch] = filter.filterRequestChanges(List(allChange, fooChange, barChange))

      patches should contain allOf (allRequestPatch, fooPatch)
      patches.length shouldBe 2
    }
  }

  describe("filterResponseChanges method") {
    it("should select those patches that apply to the response") {
      val patches: List[Patch] = filter.filterResponseChanges(List(allChange, fooChange, barChange))

      patches should contain allOf (allResponsePatch, barPatch)
      patches.length shouldBe 2
    }
  }

  describe("determineContentType method") {
    it("should match json based on a regex") {
      filter.determineContentType("application/json+butts") shouldBe Json
    }

    it("should match xml based on a regex") {
      filter.determineContentType("application/xml+butts") shouldBe Xml
    }

    it("should match other for random") {
      filter.determineContentType("foo/bar+butts") shouldBe Other
    }

    it("should match other when absent") {
      filter.determineContentType(null) shouldBe Other
      filter.determineContentType("") shouldBe Other
    }

    it("should match despite casing") {
      filter.determineContentType("application/JsOn+butts") shouldBe Json
    }
  }

  describe("filterJsonPatches method") {
    it("should select only where there is a json element") {
      val patches: List[String] = filter.filterJsonPatches(List(allRequestPatch, allResponsePatch, new Patch()))

      patches should contain allOf (allRequestPatch.getJson, allResponsePatch.getJson)
      patches.length shouldBe 2
    }
  }

  describe("applyJsonPatches method") {
    it("should apply patches") {
      val patched: JsValue = filter.applyJsonPatches(PJson.parse(testBody), List(allRequestPatch.getJson, fooPatch.getJson))

      (patched \ "all").as[String] shouldBe "request"
      (patched \ "foo").as[String] shouldBe "request"
    }
  }

  describe("doWork method") {
    it("should apply the appropriate patches to the request with simple path match") {
      requestBody("/phone") shouldBe (testJson ++ PJson.obj("all" -> "request"))
    }

    it("should apply the appropriate patches to the request with specific path match") {
      requestBody("/foo") shouldBe (testJson ++ PJson.obj("all" -> "request", "foo" -> "request"))
    }

    it("should apply nothing to the body when content type on the request is wrong") {
      requestBody("/foo", "banana/phone") shouldBe testJson
    }

    it("should return a 400 for malformed request body") {
      val request = basicRequest("/foo", "banana/json")
      request.setContent("malformed".getBytes(UTF_8))
      val response = new MockHttpServletResponse()
      val chain = new MockFilterChain()

      filter.doWork(request, response, chain)

      response.getStatus shouldBe 400
      response.getErrorMessage shouldBe "Body was unparseable as specified content type"
      chain.getRequest shouldBe null
    }

    it("should apply the appropriate patches to the response with simple path match") {
      responseBody("/foo") shouldBe (testJson ++ PJson.obj("all" -> "response"))
    }

    it("should apply the appropriate patches to the response with specific path match") {
      responseBody("/b%61rcelona") shouldBe (testJson ++ PJson.obj("all" -> "response", "bar" -> "response"))
    }

    it("should apply nothing to the body when content type on the response is wrong") {
      responseBody("/barcelona", "application/html") shouldBe testJson
    }

    it("should throw an exception when the response body is unparseable") {
      intercept[BodyUnparseableException] {
        responseBody("/barcelona", body = "malformed")
      }
    }

    it("should pass XML requests and responses through unchanged") {
      val xml = "<document/>"
      val request = basicRequest("/foo", "application/xml")
      request.setContent(xml.getBytes(UTF_8))
      val response = new MockHttpServletResponse()
      val chain: FilterChain = (incoming, outgoing) => {
        incoming should be theSameInstanceAs request
        outgoing.setContentType("application/xml")
        outgoing.getWriter.print(xml)
        outgoing.flushBuffer()
      }

      filter.doWork(request, response, chain)

      response.getContentAsString shouldBe xml
    }

    it("should preserve UTF-8 input and patch values") {
      val patch = new Patch().withJson("""[{"op":"add","path":"/message","value":"こんにちは"}]""")
      filter.configurationUpdated(new BodyPatcherConfig().withChange(new ChangeDetails().withRequest(patch)))

      requestBody("/foo", "application/json", """{"label":"café"}""") shouldBe
        PJson.obj("label" -> "café", "message" -> "こんにちは")
    }
  }

  private def requestBody(path: String, contentType: String = "banana/json", body: String = testBody): JsValue = {
    val request = basicRequest(path, contentType)
    request.setContent(body.getBytes(UTF_8))
    val chain = new MockFilterChain()
    filter.doWork(request, new MockHttpServletResponse(), chain)
    PJson.parse(chain.getRequest.getInputStream)
  }

  private def responseBody(path: String, contentType: String = "application/json", body: String = testBody): JsValue = {
    val response = new MockHttpServletResponse()
    val chain: FilterChain = (_, outgoing) => {
      outgoing.setContentType(contentType)
      outgoing.getWriter.print(body)
      outgoing.flushBuffer()
    }
    filter.doWork(basicRequest(path, "banana/json"), response, chain)
    PJson.parse(response.getContentAsByteArray)
  }

  val allRequestPatch: Patch = new Patch().withJson("""[{"op":"add", "path":"/all", "value":"request"}]""")
  val allResponsePatch: Patch = new Patch().withJson("""[{"op":"add", "path":"/all", "value":"response"}]""")
  val fooPatch: Patch = new Patch().withJson("""[{"op":"add", "path":"/foo", "value":"request"}]""")
  val barPatch: Patch = new Patch().withJson("""[{"op":"add", "path":"/bar", "value":"response"}]""")
  val allChange: ChangeDetails = new ChangeDetails()
                                        .withRequest(allRequestPatch)
                                        .withResponse(allResponsePatch)
  val fooChange: ChangeDetails = new ChangeDetails().withPath("/foo")
                                        .withRequest(fooPatch)
  val barChange: ChangeDetails = new ChangeDetails().withPath("/bar.*")
                                        .withResponse(barPatch)
  val basicConfig: BodyPatcherConfig = new BodyPatcherConfig().withChange(allChange, fooChange, barChange)

  private val testJson = PJson.obj("some" -> "json", "nested" -> PJson.obj("json" -> "object"))
  private val testBody = PJson.stringify(testJson)

  def basicRequest(uri: String, contentType: String): MockHttpServletRequest = {
    val request: MockHttpServletRequest = new MockHttpServletRequest()
    request.setContentType(contentType)
    request.setProtocol("http")
    request.setServerName("rackspace.com")
    request.setRequestURI(uri)
    request.setContent(testBody.getBytes(UTF_8))
    request
  }
}
