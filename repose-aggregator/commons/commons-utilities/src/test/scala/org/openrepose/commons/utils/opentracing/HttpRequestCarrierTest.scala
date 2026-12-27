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
package org.openrepose.commons.utils.opentracing

import org.junit.runner.RunWith
import org.openrepose.commons.utils.servlet.http.HttpServletRequestWrapper
import org.scalatest.funsuite.AnyFunSuite
import org.scalatestplus.junit.JUnitRunner
import org.springframework.mock.web.MockHttpServletRequest

import scala.jdk.CollectionConverters._

@RunWith(classOf[JUnitRunner])
class HttpRequestCarrierTest extends AnyFunSuite {
  test("absent, empty and inaccessible request headers have no entries") {
    val hidden = new MockHttpServletRequest {
      override def getHeaderNames: java.util.Enumeration[String] = null
    }
    Seq(null, new MockHttpServletRequest, hidden).foreach { request =>
      val carrier = new HttpRequestCarrier(request)
      assert(carrier.headers.isEmpty)
      assert(!carrier.iterator().hasNext)
    }
  }

  test("extraction exposes all values of each header and preserves duplicates") {
    val request = new MockHttpServletRequest
    request.addHeader("content-type", "application/json")
    request.addHeader("accept", "text/plain")
    request.addHeader("accept", "application/json")
    request.addHeader("accept", "text/plain")
    val carrier = new HttpRequestCarrier(new HttpServletRequestWrapper(request))
    val expected = Map("Content-Type" -> List("application/json"), "accept" -> List("text/plain", "application/json", "text/plain"))
    assert(carrier.headers == expected)
    val values = carrier.iterator().asScala.toList.groupMap(_.getKey)(_.getValue)
    assert(values == expected)
  }

  test("the extraction carrier rejects header injection") {
    val request = new MockHttpServletRequest
    intercept[UnsupportedOperationException] {
      new HttpRequestCarrier(request).put("X-Trace", "injected")
    }
    assert(request.getHeader("X-Trace") == null)
  }
}
