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
package org.openrepose.nodeservice.atomfeed.impl

import java.io.StringWriter
import org.scalatest.funsuite.{AnyFunSuite => FunSuite}
import java.net.URI
import java.util.Date
import java.util.concurrent.{CountDownLatch, TimeUnit}
import java.util.concurrent.atomic.AtomicInteger

import org.openrepose.nodeservice.atomfeed.impl.MockService.Response
import java.nio.charset.StandardCharsets.UTF_8
import org.apache.abdera.Abdera
import org.apache.http.{HttpRequest, HttpRequestInterceptor}
import org.apache.http.client.config.RequestConfig
import org.apache.http.impl.client.{CloseableHttpClient, HttpClients}
import org.apache.http.protocol.HttpContext
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.any
import org.mockito.Mockito.{reset, times, verify, when}
import org.mockito.{AdditionalAnswers, ArgumentCaptor}
import org.openrepose.commons.utils.http.CommonHttpHeader
import org.openrepose.core.services.httpclient.CachingHttpClientContext
import org.openrepose.nodeservice.atomfeed.impl.auth.AuthenticationRequestContextImpl
import org.openrepose.nodeservice.atomfeed.{AuthenticatedRequestFactory, AuthenticationRequestContext, AuthenticationRequestException, FeedReadRequest}
import org.scalatestplus.junit.JUnitRunner
import org.scalatestplus.mockito.MockitoSugar
import org.scalatest.{BeforeAndAfterEach}

import scala.concurrent.TimeoutException
import scala.concurrent.duration._

@RunWith(classOf[JUnitRunner])
class AtomEntryStreamBuilderTest extends FunSuite with BeforeAndAfterEach with MockitoSugar {

  val mockAuthRequestFactory = mock[AuthenticatedRequestFactory]
  val abdera = Abdera.getInstance()

  var mockAtomFeedService: MockService = _
  var httpClient: CloseableHttpClient = _

  override def afterEach(): Unit = {
    try Option(httpClient).foreach(_.close())
    finally {
      try Option(mockAtomFeedService).foreach(_.close())
      finally super.afterEach()
    }
  }

  override def beforeEach(): Unit = {
    super.beforeEach()
    // A retry must release the first response before asking for the next connection.
    httpClient = HttpClients.custom().setMaxConnTotal(1).setMaxConnPerRoute(1)
      .addInterceptorFirst(new HttpRequestInterceptor {
        override def process(request: HttpRequest, context: HttpContext): Unit = {
          assert(CachingHttpClientContext.adapt(context).getUseCache == java.lang.Boolean.FALSE)
        }
      })
      .setDefaultRequestConfig(RequestConfig.custom().setConnectionRequestTimeout(2000).build()).build()

    reset(mockAuthRequestFactory)
    when(mockAuthRequestFactory.authenticateRequest(any[FeedReadRequest], any[AuthenticationRequestContext]))
      .thenAnswer(AdditionalAnswers.returnsFirstArg())

    mockAtomFeedService = new MockService()
  }

  private def page(values: Seq[String] = Nil, next: Option[String] = None): Response = {
    val feed = abdera.newFeed()
    feed.setId("tag:openrepose.org,2007:/feed")
    feed.setTitle("Test Title")
    feed.setUpdated(new Date())
    feed.addAuthor("Repose")
    next.foreach(path => feed.addLink(mockAtomFeedService.getUrl + path, "next"))
    values.foreach { value =>
      val entry = feed.addEntry()
      entry.setId(s"tag:openrepose.org,2007:/feed/entries/$value")
      entry.setTitle(value)
      entry.setUpdated(new Date())
      entry.setContent(value)
    }
    val buffer = new StringWriter()
    feed.writeTo(buffer)
    Response(body = buffer.toString.getBytes(UTF_8), contentType = "application/atom+xml")
  }

  private def serve(response: Response = page()): Unit = {
    mockAtomFeedService.requestHandler = request =>
      if (request.getRequestURI.getPath == "/feed") response else Response(404)
    mockAtomFeedService.start()
  }

  private def readFeed() = AtomEntryStreamBuilder.build(new URI(mockAtomFeedService.getUrl + "/feed"),
    httpClient, AuthenticationRequestContextImpl("requestId", "1.0"), Some(mockAuthRequestFactory))

  test("should throw an exception if authenticating the request takes too long") {
    serve()

    val release = new CountDownLatch(1)
    val finished = new CountDownLatch(1)
    when(mockAuthRequestFactory.authenticateRequest(any[FeedReadRequest], any[AuthenticationRequestContext]))
      .thenAnswer { invocation =>
        try {
          release.await()
          invocation.getArgument[FeedReadRequest](0)
        } finally finished.countDown()
      }

    try {
      intercept[TimeoutException] {
        AtomEntryStreamBuilder.build(new URI(mockAtomFeedService.getUrl + "/feed"), httpClient,
          AuthenticationRequestContextImpl("requestId", "1.0"), Some(mockAuthRequestFactory), 100.millis)
      }
    } finally {
      release.countDown()
      assert(finished.await(10, TimeUnit.SECONDS))
    }
  }

  test("should add a tracing header to the request to the Atom service") {
    serve()

    val capturedfeedReadRequest = ArgumentCaptor.forClass(classOf[FeedReadRequest])

    reset(mockAuthRequestFactory)
    when(mockAuthRequestFactory.authenticateRequest(capturedfeedReadRequest.capture(), any[AuthenticationRequestContext]))
      .thenAnswer(AdditionalAnswers.returnsFirstArg())

    readFeed()

    assert(!capturedfeedReadRequest.getValue.getHeaders.get(CommonHttpHeader.TRACE_GUID).isEmpty)
  }

  test("rejects a null authentication result") {
    when(mockAuthRequestFactory.authenticateRequest(any[FeedReadRequest], any[AuthenticationRequestContext]))
      .thenReturn(null)
    intercept[AtomEntryStreamBuilder.AuthenticationException] {
      readFeed()
    }
  }

  test("should propagate a failure from the authentication factory") {
    reset(mockAuthRequestFactory)
    when(mockAuthRequestFactory.authenticateRequest(any[FeedReadRequest], any[AuthenticationRequestContext]))
      .thenThrow(new AuthenticationRequestException("Failed to authenticate the request."))

    serve()

    intercept[AuthenticationRequestException] {
      readFeed()
    }
  }

  test("uses the request returned by the authentication factory") {
    serve(page(List("replacement")))
    val target = new FeedReadRequest(new URI(mockAtomFeedService.getUrl + "/feed"))
    when(mockAuthRequestFactory.authenticateRequest(any[FeedReadRequest], any[AuthenticationRequestContext])).thenReturn(target)
    val entries = AtomEntryStreamBuilder.build(new URI(mockAtomFeedService.getUrl + "/initial"),
      httpClient, AuthenticationRequestContextImpl("requestId", "1.0"), Some(mockAuthRequestFactory))
    assert(entries.head.getContent == "replacement")
  }

  test("returns all entries of an unauthenticated feed in document order") {
    serve(page(List("one", "two")))
    val entries = AtomEntryStreamBuilder.build(new URI(mockAtomFeedService.getUrl + "/feed"),
      httpClient, AuthenticationRequestContextImpl("requestId", "1.0"))
    assert(entries.map(_.getContent).toList == List("one", "two"))
  }

  test("reads each page once and fetches the next page only when needed") {
    val first = page(List("one"), Some("/feed2"))
    val second = page(List("two"))
    val requests = new AtomicInteger()
    mockAtomFeedService.requestHandler = { request =>
      requests.incrementAndGet()
      if (request.getRequestURI.getPath == "/feed") first else second
    }
    mockAtomFeedService.start()

    val entries = readFeed()
    assert(entries.head.getContent == "one")
    assert(requests.get() == 1)
    assert(entries.map(_.getContent).toList == List("one", "two"))
    assert(requests.get() == 2)
  }

  test("releases the first response before retrying rejected credentials in a one-connection pool") {
    serve(Response(403, "denied".getBytes(UTF_8)))
    intercept[AtomEntryStreamBuilder.ClientErrorException](readFeed())
    verify(mockAuthRequestFactory, times(2)).onInvalidCredentials()
    verify(mockAuthRequestFactory, times(2)).authenticateRequest(any[FeedReadRequest], any[AuthenticationRequestContext])
  }

  test("retries once when authentication fails after an empty first page") {
    val first = page(next = Some("/feed2"))
    mockAtomFeedService.requestHandler = request =>
      if (request.getRequestURI.getPath == "/feed") first else Response(403, "denied".getBytes(UTF_8))
    mockAtomFeedService.start()

    intercept[AtomEntryStreamBuilder.ClientErrorException](readFeed())
    verify(mockAuthRequestFactory, times(2)).onInvalidCredentials()
    verify(mockAuthRequestFactory, times(3)).authenticateRequest(any[FeedReadRequest], any[AuthenticationRequestContext])
  }
}
