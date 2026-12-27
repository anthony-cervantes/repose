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
package com.rackspace.com.papi.components.checker

import java.util
import com.rackspace.com.papi.components.checker.servlet.{CheckerServletRequest, HttpServletRequestMap}
import com.rackspace.com.papi.components.checker.step.base.StepContext
import com.rackspace.com.papi.components.checker.step.startend.URLFail
import net.sf.saxon.s9api.XdmMap
import org.junit.runner.RunWith
import org.scalatest.funsuite.AnyFunSuite
import org.scalatestplus.junit.JUnitRunner
import org.springframework.mock.web.MockHttpServletRequest

import scala.jdk.CollectionConverters._

@RunWith(classOf[JUnitRunner])
class HttpServletRequestMapTest extends AnyFunSuite {
  test("the request and header maps support read-only Java map operations") {
    val request = new MockHttpServletRequest("GET", "/accounts")
    request.addHeader("X-Role", "user")
    request.addHeader("X-Role", "admin")
    val fields = new HttpServletRequestMap(request)
    assert(fields.keySet().asScala == Set("method", "uri", "headers"))
    assert(fields.containsValue("GET"))
    assert(fields.values().contains("/accounts"))
    assert(fields.get("missing") == null)

    val headers = fields.get("headers").asInstanceOf[util.Map[String, util.List[String]]]
    assert(headers.keySet().asScala == Set("x-role"))
    assert(headers.get("X-ROLE").asScala.toList == List("user", "admin"))
    assert(headers.values().size() == 1)
    assert(headers.get("missing") == null)
    intercept[UnsupportedOperationException](fields.put("uri", "/different"))
    intercept[UnsupportedOperationException](headers.clear())
  }

  test("a servlet that hides header names presents an empty header map") {
    val request = new MockHttpServletRequest("POST", "/items") {
      override def getHeaderNames: util.Enumeration[String] = null
    }
    val fields = new HttpServletRequestMap(request)
    assert(fields.get("headers").asInstanceOf[util.Map[?, ?]].isEmpty)
  }

  test("Saxon sees a single cached snapshot of the URI, method and repeated headers") {
    val raw = new MockHttpServletRequest("POST", "/accounts")
    raw.addHeader("X-Role", "user")
    raw.addHeader("X-Role", "admin")
    val request = new CheckerServletRequest(raw)
    val snapshot = request.asXdmValue.asInstanceOf[XdmMap]
    assert(snapshot.get("method").itemAt(0).getStringValue == "POST")
    assert(snapshot.get("uri").itemAt(0).getStringValue == "/accounts")
    val headers = snapshot.get("headers").asInstanceOf[XdmMap]
    assert(headers.get("x-role").iterator().asScala.map(_.getStringValue).toList == List("user", "admin"))
    raw.addHeader("X-Late", "ignored")
    assert(request.asXdmValue eq snapshot)
    assert(headers.get("x-late") == null)
  }

  test("path errors identify the first unmatched segment without a trailing path") {
    val request = new CheckerServletRequest(new MockHttpServletRequest("GET", "/v1/accounts/stats"))
    val step = new URLFail("url", "missing", 1L)
    def failure(level: Int) = step.check(request, null, null, StepContext(uriLevel = level)).map(_.message)
    assert(failure(0).contains("Resource not found: /{v1}"))
    assert(failure(1).contains("Resource not found: /v1/{accounts}"))
    assert(failure(2).contains("Resource not found: /v1/accounts/{stats}"))
    assert(failure(3).isEmpty)
  }

  test("invalid request URIs retain the parser error without supplying path segments") {
    val request = new CheckerServletRequest(new MockHttpServletRequest("GET", "/bad%ZZ"))
    assert(request.parsedRequestURI._2.isDefined)
    assert(request.URISegment.isEmpty)
  }
}
