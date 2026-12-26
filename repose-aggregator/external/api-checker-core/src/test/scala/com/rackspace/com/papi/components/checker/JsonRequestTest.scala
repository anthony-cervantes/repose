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

import java.nio.charset.StandardCharsets.UTF_8

import com.rackspace.com.papi.components.checker.servlet.CheckerServletRequest
import com.rackspace.com.papi.components.checker.step.WellFormedJSON
import com.rackspace.com.papi.components.checker.step.base.{Step, StepContext}
import org.junit.runner.RunWith
import org.scalatest.funsuite.AnyFunSuite
import org.scalatestplus.junit.JUnitRunner
import org.springframework.mock.web.MockHttpServletRequest

@RunWith(classOf[JUnitRunner])
class JsonRequestTest extends AnyFunSuite {
  private val step = new WellFormedJSON("json", "body", 5L, Array.empty[Step])
  private val context = StepContext()

  private def request(body: String): CheckerServletRequest = {
    val raw = new MockHttpServletRequest("POST", "/")
    raw.setContent(body.getBytes(UTF_8))
    new CheckerServletRequest(raw)
  }

  test("a JSON request is parsed once, available to Saxon and replayed to the next filter") {
    val body = """{"items":[1,true,null],"message":"café"}"""
    val req = request(body)
    assert(step.checkStep(req, null, null, context).contains(context))
    val parsed = req.parsedJSON
    assert(parsed.get("message").asText() == "café")
    assert(req.parsedJSONSequence != null)
    assert(step.checkStep(req, null, null, context).contains(context))
    assert(req.parsedJSON eq parsed)
    assert(new String(req.getInputStream.readAllBytes(), UTF_8) == body)
    assert(req.parsedJSON == null)
  }

  test("malformed and empty input retain the failure priority and clear the request stream") {
    Seq("{", "").foreach { body =>
      val req = request(body)
      assert(step.checkStep(req, null, null, context).isEmpty)
      assert(req.contentError != null)
      assert(req.contentErrorPriority == 5L)
      assert(req.getInputStream.read() == -1)
    }
  }
}
