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
package org.openrepose.filters.keystonev2basicauth

import jakarta.servlet.FilterConfig
import jakarta.servlet.http.HttpServletResponse._
import org.apache.logging.log4j.LogManager
import org.apache.logging.log4j.core.LoggerContext
import org.apache.logging.log4j.core.test.appender.ListAppender
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.nullable
import org.mockito.Mockito.{times, verify, verifyNoInteractions, when}
import org.openrepose.commons.utils.servlet.filter.FilterAction
import org.openrepose.commons.utils.servlet.http.HttpServletRequestWrapper
import org.openrepose.core.services.config.ConfigurationService
import org.openrepose.core.services.datastore.{Datastore, DatastoreService}
import org.openrepose.core.services.httpclient.{HttpClientService, HttpClientServiceClient}
import org.openrepose.filters.keystonev2basicauth.config.KeystoneV2BasicAuthConfig
import org.scalatest.BeforeAndAfterEach
import org.scalatest.funspec.AnyFunSpec
import org.scalatest.matchers.should.Matchers
import org.scalatestplus.junit.JUnitRunner
import org.scalatestplus.mockito.MockitoSugar
import org.springframework.http.HttpHeaders
import org.springframework.mock.web.{MockFilterChain, MockHttpServletRequest, MockHttpServletResponse}

import scala.jdk.CollectionConverters._

@RunWith(classOf[JUnitRunner])
class KeystoneV2BasicAuthFilterTest extends AnyFunSpec with BeforeAndAfterEach with Matchers with MockitoSugar {
  private var datastore: Datastore = _
  private var clientService: HttpClientService = _
  private var filter: KeystoneV2BasicAuthFilter = _

  override def beforeEach(): Unit = {
    super.beforeEach()
    val datastoreService = mock[DatastoreService]
    datastore = mock[Datastore]
    when(datastoreService.getDefaultDatastore).thenReturn(datastore)
    clientService = mock[HttpClientService]
    val client = mock[HttpClientServiceClient]
    when(clientService.getClient(nullable(classOf[String]))).thenReturn(client)
    filter = new KeystoneV2BasicAuthFilter(mock[ConfigurationService], clientService, datastoreService)
  }

  it("warns that the filter requires a downstream authentication filter") {
    val ctx = LogManager.getContext(false).asInstanceOf[LoggerContext]
    val appender = ctx.getConfiguration.getAppender("List0").asInstanceOf[ListAppender].clear
    filter.init(mock[FilterConfig])
    val messages = appender.getEvents.asScala.map(_.getMessage.getFormattedMessage)
    messages.count(_.contains("This filter cannot be used alone, it requires an AuthFilter after it.")) shouldBe 1
  }

  it("initializes and obtains a client on every configuration update") {
    val config = new KeystoneV2BasicAuthConfig
    filter.isInitialized shouldBe false
    filter.configurationUpdated(config)
    filter.isInitialized shouldBe true
    filter.configurationUpdated(config)
    verify(clientService, times(2)).getClient(nullable(classOf[String]))
  }

  it("rejects requests until it receives a configuration") {
    val chain = new MockFilterChain
    val response = new MockHttpServletResponse
    filter.doFilter(new MockHttpServletRequest, response, chain)
    response.getStatus shouldBe SC_SERVICE_UNAVAILABLE
    chain.getRequest shouldBe null
  }

  it("passes a request without credentials through the chain and handles the response") {
    val chain = new MockFilterChain
    val request = new MockHttpServletRequest
    val response = new MockHttpServletResponse
    filter.configurationUpdated(new KeystoneV2BasicAuthConfig)
    filter.handleRequest(new HttpServletRequestWrapper(request), response) shouldBe FilterAction.PROCESS_RESPONSE
    response.setStatus(SC_UNAUTHORIZED)
    filter.doFilter(request, response, chain)

    chain.getRequest shouldBe a[HttpServletRequestWrapper]
    chain.getResponse shouldBe response
    response.getHeader(HttpHeaders.WWW_AUTHENTICATE) shouldBe "Basic realm=\"RAX-KEY\""
    verifyNoInteractions(datastore)
  }

  Seq(SC_OK, SC_NO_CONTENT, SC_UNAUTHORIZED, SC_FORBIDDEN).foreach { status =>
    it(s"preserves status $status and challenges cached credentials only on authentication failures") {
      val request = new MockHttpServletRequest
      request.addHeader(HttpHeaders.AUTHORIZATION, "Basic dXNlcjprZXk=")
      val response = new MockHttpServletResponse
      response.addHeader(HttpHeaders.WWW_AUTHENTICATE, "Bearer")
      response.setStatus(status)

      filter.handleResponse(request, response)

      response.getStatus shouldBe status
      val challenges = response.getHeaders(HttpHeaders.WWW_AUTHENTICATE).asScala.toList
      if (status == SC_UNAUTHORIZED || status == SC_FORBIDDEN) {
        challenges shouldBe List("Bearer", "Basic realm=\"RAX-KEY\"")
        verify(datastore).remove("TOKEN:dXNlcjprZXk=")
      } else {
        challenges shouldBe List("Bearer")
        verifyNoInteractions(datastore)
      }
    }
  }
}
