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
package org.openrepose.filters.scripting

import java.net.URL
import org.scalatest.funspec.{AnyFunSpec => FunSpec}
import org.scalatest.matchers.should.Matchers
import jakarta.servlet.http.{HttpServletRequest, HttpServletResponse}

import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.{any, anyString, same}
import org.mockito.Mockito.verify
import javax.script.ScriptException
import org.openrepose.core.services.config.ConfigurationService
import org.openrepose.filters.scripting.config.{ScriptingConfig, ScriptingLanguages}
import org.scalatestplus.junit.JUnitRunner
import org.scalatestplus.mockito.MockitoSugar

import org.springframework.mock.web.{MockFilterChain, MockFilterConfig, MockHttpServletRequest, MockHttpServletResponse}

@RunWith(classOf[JUnitRunner])
class ScriptingFilterTest extends FunSpec with Matchers with MockitoSugar {

  private def config(language: ScriptingLanguages, script: String): ScriptingConfig = {
    val config = new ScriptingConfig()
    config.setLanguage(language)
    config.setValue(script)
    config
  }

  it("should return a 503 if the filter has not yet initialized") {
    val filter = new ScriptingFilter(null)
    val response = new MockHttpServletResponse()

    filter.doFilter(null, response, null)

    response.getStatus shouldBe HttpServletResponse.SC_SERVICE_UNAVAILABLE
  }

  it("should register to a configuration on init") {
    val configurationService = mock[ConfigurationService]
    val filter = new ScriptingFilter(configurationService)

    filter.init(new MockFilterConfig())

    verify(configurationService).subscribeTo(any[String](), anyString(), any[URL], same(filter), any[Class[ScriptingConfig]])
  }

  it("should unregister from a configuration on destroy") {
    val configurationService = mock[ConfigurationService]
    val filter = new ScriptingFilter(configurationService)

    filter.destroy()

    verify(configurationService).unsubscribeFrom(any[String](), same(filter))
  }

  ScriptingLanguages.values().foreach { language =>
    it(s"runs ${language.value()} before and after the filter chain") {
      val filter = new ScriptingFilter(mock[ConfigurationService])
      val chain = new MockFilterChain()
      val response = new MockHttpServletResponse()
      val call = language match {
        case ScriptingLanguages.LUA | ScriptingLanguages.LUAJ => ":"
        case _ => "."
      }
      val script =
        s"""request${call}addHeader("X-Request", "before")
           |filterChain${call}doFilter(request, response)
           |response${call}addHeader("X-Response", "after")
           |""".stripMargin
      filter.configurationUpdated(config(language, script))
      filter.doFilter(new MockHttpServletRequest(), response, chain)

      chain.getRequest.asInstanceOf[HttpServletRequest].getHeader("X-Request") shouldBe "before"
      response.getHeader("X-Response") shouldBe "after"
    }
  }

  it("keeps the previous script after a failed reload") {
    val filter = new ScriptingFilter(mock[ConfigurationService])
    val broken = config(ScriptingLanguages.JAVASCRIPT, "function (")
    intercept[ScriptException](filter.configurationUpdated(broken))
    filter.isInitialized shouldBe false

    filter.configurationUpdated(config(ScriptingLanguages.JAVASCRIPT, """response.addHeader("X-Active", "yes")"""))
    intercept[ScriptException](filter.configurationUpdated(broken))

    val response = new MockHttpServletResponse()
    filter.doFilter(new MockHttpServletRequest(), response, new MockFilterChain())
    response.getHeader("X-Active") shouldBe "yes"
  }

  it("should return a 500 if the script throws an exception") {
    val filter = new ScriptingFilter(mock[ConfigurationService])
    val filterChain = new MockFilterChain()
    filter.configurationUpdated(config(ScriptingLanguages.JAVASCRIPT, """throw "EXCEPTION" """))

    val request = new MockHttpServletRequest()
    val response = new MockHttpServletResponse()

    filter.doFilter(request, response, filterChain)

    filterChain.getRequest shouldBe null
    response.getStatus shouldBe HttpServletResponse.SC_INTERNAL_SERVER_ERROR
  }
}
