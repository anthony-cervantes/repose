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
package org.openrepose.nodeservice.atomfeed.impl.auth

import java.net.URI

import jakarta.servlet.http.HttpServletResponse.{SC_FORBIDDEN, SC_OK}
import org.apache.http.{HttpEntityEnclosingRequest, HttpVersion}
import org.apache.http.client.entity.EntityBuilder
import org.apache.http.client.methods.{CloseableHttpResponse, HttpPost, HttpUriRequest}
import org.apache.http.message.BasicHttpResponse
import org.apache.http.protocol.HttpContext
import org.apache.http.util.EntityUtils
import org.junit.runner.RunWith
import org.mockito.ArgumentCaptor
import org.mockito.ArgumentMatchers.any
import org.mockito.Mockito.{times, verify, when}
import org.openrepose.commons.utils.http.CommonHttpHeader
import org.openrepose.core.services.httpclient.{CachingHttpClientContext, HttpClientService, HttpClientServiceClient}
import org.openrepose.docs.repose.atom_feed_service.v1.{AtomFeedConfigType, OpenStackIdentityV2AuthenticationType}
import org.openrepose.nodeservice.atomfeed.{AuthenticationRequestException, FeedReadRequest}
import org.scalatest.funsuite.AnyFunSuite
import org.scalatestplus.junit.JUnitRunner
import org.scalatestplus.mockito.MockitoSugar
import play.api.libs.json.Json

@RunWith(classOf[JUnitRunner])
class OpenStackIdentityV2AuthenticatedRequestFactoryTest extends AnyFunSuite with MockitoSugar {
  private class Response(code: Int, body: String) extends BasicHttpResponse(HttpVersion.HTTP_1_1, code, null)
    with CloseableHttpResponse {
    setEntity(EntityBuilder.create().setText(body).build())
    var closed = false
    override def close(): Unit = closed = true
  }

  private class Fixture {
    val client = mock[HttpClientServiceClient]
    private val service = mock[HttpClientService]
    when(service.getClient("pool")).thenReturn(client)
    private val feed = new AtomFeedConfigType()
    feed.setConnectionPoolId("pool")
    private val config = new OpenStackIdentityV2AuthenticationType()
    config.setUri("http://identity.example")
    config.setUsername("usr")
    config.setPassword("pwd")
    val factory = new OpenStackIdentityV2AuthenticatedRequestFactory(feed, config, service)

    def authenticate(): String = {
      val request = new FeedReadRequest(new URI("http://example.com/feed"))
      factory.authenticateRequest(request, AuthenticationRequestContextImpl("requestId", "1.0"))
      request.getHeaders.get(CommonHttpHeader.AUTH_TOKEN).get(0)
    }
  }

  test("posts the configured credentials and tracing header, bypasses the shared HTTP cache and closes the response") {
    val fixture = new Fixture
    val response = new Response(SC_OK, """{"access":{"token":{"id":"test-token"}}}""")
    when(fixture.client.execute(any[HttpUriRequest], any[HttpContext])).thenReturn(response)
    assert(fixture.authenticate() == "test-token")
    val request = ArgumentCaptor.forClass(classOf[HttpUriRequest])
    val context = ArgumentCaptor.forClass(classOf[HttpContext])
    verify(fixture.client).execute(request.capture(), context.capture())
    val post = request.getValue
    assert(post.getMethod == HttpPost.METHOD_NAME)
    assert(post.getURI.toString == "http://identity.example/v2.0/tokens")
    assert(post.containsHeader(CommonHttpHeader.TRACE_GUID))
    val body = Json.parse(EntityUtils.toByteArray(post.asInstanceOf[HttpEntityEnclosingRequest].getEntity))
    assert(body == Json.obj("auth" -> Json.obj("passwordCredentials" -> Json.obj("username" -> "usr", "password" -> "pwd"))))
    assert(CachingHttpClientContext.adapt(context.getValue).getUseCache == java.lang.Boolean.FALSE)
    assert(response.closed)
  }

  for ((reason, code, body) <- Seq(
    ("non-JSON", SC_OK, "not JSON"),
    ("missing token ID", SC_OK, """{"access":{"token":{}}}"""),
    ("forbidden", SC_FORBIDDEN, "denied")
  )) {
    test(s"rejects a $reason response and closes it") {
      val fixture = new Fixture
      val response = new Response(code, body)
      when(fixture.client.execute(any[HttpUriRequest], any[HttpContext])).thenReturn(response)
      val error = intercept[AuthenticationRequestException](fixture.authenticate())
      if (code != SC_OK) assert(error.getCause.getMessage.contains(code.toString))
      assert(response.closed)
    }
  }

  test("an invalidated token is replaced on the next request") {
    val fixture = new Fixture
    val first = new Response(SC_OK, """{"access":{"token":{"id":"first"}}}""")
    val second = new Response(SC_OK, """{"access":{"token":{"id":"second"}}}""")
    when(fixture.client.execute(any[HttpUriRequest], any[HttpContext])).thenReturn(first, second)
    assert(fixture.authenticate() == "first")
    assert(fixture.authenticate() == "first")
    fixture.factory.onInvalidCredentials()
    assert(fixture.authenticate() == "second")
    verify(fixture.client, times(2)).execute(any[HttpUriRequest], any[HttpContext])
    assert(first.closed && second.closed)
  }
}
