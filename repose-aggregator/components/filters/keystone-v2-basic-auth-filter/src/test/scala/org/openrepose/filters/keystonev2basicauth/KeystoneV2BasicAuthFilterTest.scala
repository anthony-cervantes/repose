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

import java.util.concurrent.TimeUnit

import jakarta.servlet.FilterConfig
import jakarta.servlet.http.HttpServletResponse._
import org.apache.logging.log4j.LogManager
import org.apache.logging.log4j.core.LoggerContext
import org.apache.logging.log4j.core.test.appender.ListAppender
import org.apache.http.client.methods.{CloseableHttpResponse, HttpUriRequest}
import org.apache.http.client.utils.DateUtils
import org.apache.http.entity.StringEntity
import org.apache.http.message.{BasicHeader, BasicStatusLine}
import org.apache.http.protocol.HttpContext
import org.apache.http.util.EntityUtils
import org.apache.http.{Header, HttpEntityEnclosingRequest, HttpVersion}
import org.junit.runner.RunWith
import org.mockito.ArgumentCaptor
import org.mockito.ArgumentMatchers.{any, nullable}
import org.mockito.Mockito.{times, verify, verifyNoInteractions, verifyNoMoreInteractions, when}
import org.openrepose.commons.utils.http.CommonHttpHeader
import org.openrepose.commons.utils.servlet.filter.FilterAction
import org.openrepose.commons.utils.servlet.http.HttpServletRequestWrapper
import org.openrepose.core.services.config.ConfigurationService
import org.openrepose.core.services.datastore.{Datastore, DatastoreService}
import org.openrepose.core.services.httpclient.{HttpClientService, HttpClientServiceClient}
import org.openrepose.filters.keystonev2basicauth.config.{DelegatingType, KeystoneV2BasicAuthConfig, SecretType}
import org.scalatest.BeforeAndAfterEach
import org.scalatest.funspec.AnyFunSpec
import org.scalatest.matchers.should.Matchers
import org.scalatestplus.junit.JUnitRunner
import org.scalatestplus.mockito.MockitoSugar
import org.springframework.http.HttpHeaders
import org.springframework.mock.web.{MockFilterChain, MockHttpServletRequest, MockHttpServletResponse}

import scala.jdk.CollectionConverters._
import scala.xml.XML

@RunWith(classOf[JUnitRunner])
class KeystoneV2BasicAuthFilterTest extends AnyFunSpec with BeforeAndAfterEach with Matchers with MockitoSugar {
  private val encoded = "dXNlcjprZXk="
  private val tokenKey = s"TOKEN:$encoded"
  private val tokenHeader = "X-Auth-Token"
  private var client: HttpClientServiceClient = _
  private var datastore: Datastore = _
  private var clientService: HttpClientService = _
  private var filter: KeystoneV2BasicAuthFilter = _

  override def beforeEach(): Unit = {
    super.beforeEach()
    val datastoreService = mock[DatastoreService]
    datastore = mock[Datastore]
    when(datastoreService.getDefaultDatastore).thenReturn(datastore)
    clientService = mock[HttpClientService]
    client = mock[HttpClientServiceClient]
    when(clientService.getClient(nullable(classOf[String]))).thenReturn(client)
    filter = new KeystoneV2BasicAuthFilter(mock[ConfigurationService], clientService, datastoreService)
  }

  private def configure(secret: SecretType = SecretType.API_KEY, ttl: Int = 12000, delegate: Boolean = false): Unit = {
    val config = new KeystoneV2BasicAuthConfig
    config.setKeystoneV2ServiceUri("https://identity.example")
    config.setTokenCacheTimeoutMillis(ttl)
    config.setSecretType(secret)
    if (delegate) config.setDelegating(new DelegatingType)
    filter.configurationUpdated(config)
  }

  private def identity(status: Int, content: String = ""): CloseableHttpResponse = {
    val response = mock[CloseableHttpResponse]
    when(response.getStatusLine).thenReturn(new BasicStatusLine(HttpVersion.HTTP_1_1, status, "test"))
    when(response.getEntity).thenReturn(new StringEntity(content))
    when(response.getHeaders(HttpHeaders.RETRY_AFTER)).thenReturn(Array[Header](new BasicHeader(HttpHeaders.RETRY_AFTER, "15")))
    when(client.execute(any(classOf[HttpUriRequest]), any(classOf[HttpContext]))).thenReturn(response)
    response
  }

  private def request(): MockHttpServletRequest = {
    val req = new MockHttpServletRequest
    req.addHeader(HttpHeaders.AUTHORIZATION, s"Basic $encoded")
    req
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

  it("leaves an existing token untouched regardless of header case") {
    configure()
    val req = request()
    req.addHeader("x-auth-token", "existing")
    val chain = new MockFilterChain
    filter.doFilter(req, new MockHttpServletResponse, chain)
    chain.getRequest.asInstanceOf[HttpServletRequestWrapper].getHeader(tokenHeader) shouldBe "existing"
    verifyNoInteractions(datastore, client)
  }

  it("uses the first Basic header and returns a cached token without contacting identity") {
    configure()
    when(datastore.get(tokenKey)).thenReturn("cached")
    val req = new MockHttpServletRequest
    req.addHeader(HttpHeaders.AUTHORIZATION, "BasicOther value")
    req.addHeader(HttpHeaders.AUTHORIZATION, s"bAsIc  $encoded")
    req.addHeader(HttpHeaders.AUTHORIZATION, "Basic ignored")
    val wrapped = new HttpServletRequestWrapper(req)
    filter.handleRequest(wrapped, new MockHttpServletResponse) shouldBe FilterAction.PROCESS_RESPONSE
    wrapped.getHeader(tokenHeader) shouldBe "cached"
    verifyNoInteractions(client)
  }

  Seq((SecretType.API_KEY, "apiKey", 12000), (SecretType.PASSWORD, "password", 0)).foreach { case (secret, attribute, ttl) =>
    it(s"exchanges $secret for a token, propagates tracing, and respects the cache timeout") {
      configure(secret, ttl)
      val upstream = identity(SC_OK, """<access><token id="issued"/></access>""")
      val req = request()
      req.addHeader(CommonHttpHeader.TRACE_GUID, "trace")
      val wrapped = new HttpServletRequestWrapper(req)
      filter.handleRequest(wrapped, new MockHttpServletResponse) shouldBe FilterAction.PROCESS_RESPONSE
      wrapped.getHeader(tokenHeader) shouldBe "issued"

      val sent = ArgumentCaptor.forClass(classOf[HttpUriRequest])
      verify(client).execute(sent.capture(), any(classOf[HttpContext]))
      verify(upstream).close()
      val post = sent.getValue
      post.getMethod shouldBe "POST"
      post.getURI.toString shouldBe "https://identity.example/v2.0/tokens"
      post.getFirstHeader(CommonHttpHeader.TRACE_GUID).getValue shouldBe "trace"
      val body = XML.loadString(EntityUtils.toString(post.asInstanceOf[HttpEntityEnclosingRequest].getEntity))
      val credentials = body \ (attribute + "Credentials")
      (credentials \ "@username").text shouldBe "user"
      (credentials \ ("@" + attribute)).text shouldBe "key"
      if (ttl > 0) verify(datastore).put(tokenKey, "issued", ttl, TimeUnit.MILLISECONDS)
      verify(datastore).get(tokenKey)
      verifyNoMoreInteractions(datastore)
    }
  }

  Seq(400 -> 401, 401 -> 401, 403 -> 403, 404 -> 401, 413 -> 503, 429 -> 503, 500 -> 500).foreach {
    case (upstreamStatus, expectedStatus) =>
      it(s"maps identity status $upstreamStatus to $expectedStatus without forwarding the request") {
        configure()
        val upstream = identity(upstreamStatus)
        val response = new MockHttpServletResponse
        val chain = new MockFilterChain
        filter.doFilter(request(), response, chain)
        chain.getRequest shouldBe null
        response.getStatus shouldBe expectedStatus
        verify(upstream).close()
        if (expectedStatus == SC_UNAUTHORIZED) {
          response.getHeader(HttpHeaders.WWW_AUTHENTICATE) shouldBe "Basic realm=\"RAX-KEY\""
          verify(datastore).remove(tokenKey)
        }
        if (expectedStatus == SC_SERVICE_UNAVAILABLE) response.getHeader(HttpHeaders.RETRY_AFTER) shouldBe "15"
      }
  }

  it("supplies a retry date if the identity service omitted one") {
    configure()
    val upstream = identity(429)
    when(upstream.getHeaders(HttpHeaders.RETRY_AFTER)).thenReturn(Array.empty[Header])
    val response = new MockHttpServletResponse
    filter.doFilter(request(), response, new MockFilterChain)
    response.getStatus shouldBe SC_SERVICE_UNAVAILABLE
    DateUtils.parseDate(response.getHeader(HttpHeaders.RETRY_AFTER)) should not be null
    verify(upstream).close()
  }

  it("challenges incomplete credentials without sending them to identity") {
    configure()
    val req = new MockHttpServletRequest
    req.addHeader(HttpHeaders.AUTHORIZATION, "Basic dXNlcjo=")
    val response = new MockHttpServletResponse
    filter.doFilter(req, response, new MockFilterChain)
    response.getStatus shouldBe SC_UNAUTHORIZED
    verifyNoInteractions(client)
  }

  it("delegates the failure instead of challenging the client when configured") {
    configure(delegate = true)
    identity(SC_UNAUTHORIZED)
    val wrapped = new HttpServletRequestWrapper(request())
    val response = new MockHttpServletResponse
    filter.handleRequest(wrapped, response) shouldBe FilterAction.PROCESS_RESPONSE
    wrapped.getHeader("X-Delegated") should include("status_code=401")
    response.getStatus shouldBe SC_OK
    response.containsHeader(HttpHeaders.WWW_AUTHENTICATE) shouldBe false
  }

  it("never forwards or caches an empty token from a successful identity response") {
    configure()
    val upstream = identity(SC_OK, "<access/>")
    val response = new MockHttpServletResponse
    val wrapped = new HttpServletRequestWrapper(request())
    filter.handleRequest(wrapped, response) shouldBe FilterAction.RETURN
    response.getStatus shouldBe SC_INTERNAL_SERVER_ERROR
    wrapped.getHeader(tokenHeader) shouldBe null
    verify(upstream).close()
    verify(datastore).get(tokenKey)
    verifyNoMoreInteractions(datastore)
  }

  Seq(SC_OK, SC_NO_CONTENT, SC_UNAUTHORIZED, SC_FORBIDDEN).foreach { status =>
    it(s"preserves status $status and challenges cached credentials only on authentication failures") {
      val request = new MockHttpServletRequest
      request.addHeader(HttpHeaders.AUTHORIZATION, s"Basic $encoded")
      val response = new MockHttpServletResponse
      response.addHeader(HttpHeaders.WWW_AUTHENTICATE, "Bearer")
      response.setStatus(status)

      filter.handleResponse(request, response)

      response.getStatus shouldBe status
      val challenges = response.getHeaders(HttpHeaders.WWW_AUTHENTICATE).asScala.toList
      if (status == SC_UNAUTHORIZED || status == SC_FORBIDDEN) {
        challenges shouldBe List("Bearer", "Basic realm=\"RAX-KEY\"")
        verify(datastore).remove(tokenKey)
      } else {
        challenges shouldBe List("Bearer")
        verifyNoInteractions(datastore)
      }
    }
  }
}
