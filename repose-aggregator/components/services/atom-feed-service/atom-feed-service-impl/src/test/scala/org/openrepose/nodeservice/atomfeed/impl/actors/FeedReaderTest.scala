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
package org.openrepose.nodeservice.atomfeed.impl.actors

import java.io.StringWriter
import org.scalatest.funsuite.{AnyFunSuiteLike => FunSuiteLike}
import java.util.Date

import org.openrepose.nodeservice.atomfeed.impl.MockService.Response
import java.nio.charset.StandardCharsets.UTF_8
import org.apache.pekko.testkit.{TestActorRef, TestKit, TestProbe}
import org.openrepose.nodeservice.atomfeed.impl.AtomFeedTestKit
import io.opentracing.Tracer.SpanBuilder
import io.opentracing.{Scope, Span, Tracer}
import org.apache.abdera.Abdera
import org.apache.abdera.model.Feed
import org.apache.http.{HttpHost, HttpRequest}
import org.apache.http.client.methods.CloseableHttpResponse
import org.apache.http.protocol.HttpContext
import org.apache.http.impl.client.{CloseableHttpClient, HttpClients}
import org.apache.pekko.actor.ActorSystem
import org.junit.runner.RunWith
import org.mockito.{AdditionalAnswers, ArgumentCaptor}
import org.mockito.ArgumentMatchers.{any, anyString}
import org.mockito.Mockito.{verify, when}
import org.openrepose.commons.utils.logging.TracingKey
import org.openrepose.core.services.httpclient.{HttpClientService, HttpClientServiceClient}
import org.openrepose.docs.repose.atom_feed_service.v1.EntryOrderType
import org.openrepose.nodeservice.atomfeed.impl.MockService
import org.openrepose.nodeservice.atomfeed.impl.actors.FeedReader.{CancelScheduledReading, ReadFeed, ScheduleReading}
import org.openrepose.nodeservice.atomfeed.impl.actors.Notifier._
import org.openrepose.nodeservice.atomfeed.impl.actors.NotifierManager.Notify
import org.openrepose.nodeservice.atomfeed.{AuthenticatedRequestFactory, AuthenticationRequestContext, FeedReadRequest}
import org.scalatestplus.junit.JUnitRunner
import org.scalatestplus.mockito.MockitoSugar
import org.scalatest.{BeforeAndAfterEach}
import org.slf4j.MDC

import scala.concurrent.duration._

@RunWith(classOf[JUnitRunner])
class FeedReaderTest
  extends TestKit(ActorSystem("FeedReaderTest")) with FunSuiteLike with BeforeAndAfterEach with MockitoSugar with AtomFeedTestKit {

  private var mockAuthRequestFactory: AuthenticatedRequestFactory = _
  var notifierProbe: TestProbe = _
  val abdera = Abdera.getInstance()

  var feed: Feed = _
  var actorRef: TestActorRef[FeedReader] = _
  var mockAtomFeedService: MockService = _
  var mockHttpClientService: HttpClientService = _
  private var client: CloseableHttpClient = _
  var mockTracer: Tracer = _
  var mockSpanBuilder: SpanBuilder = _
  var mockScope: Scope = _
  var mockSpan: Span = _

  override def afterEach(): Unit = {
    try {
      // A scheduled poll can still be using the client when the test completes.
      Option(actorRef).foreach { reader =>
        watch(reader)
        system.stop(reader)
        expectTerminated(reader, 10.seconds)
      }
    } finally {
      try Option(client).foreach(_.close())
      finally {
        try Option(mockAtomFeedService).foreach(_.close())
        finally super.afterEach()
      }
    }
  }

  override def beforeEach(): Unit = {
    super.beforeEach()
    actorRef = null
    notifierProbe = TestProbe()
    mockHttpClientService = mock[HttpClientService]
    client = HttpClients.createDefault()
    when(mockHttpClientService.getClient(anyString)).thenReturn(new HttpClientServiceClient(null, null, null) {
      override protected def doExecute(target: HttpHost, request: HttpRequest, context: HttpContext): CloseableHttpResponse =
        client.execute(target, request, context)
    })

    mockTracer = mock[Tracer]
    mockSpanBuilder = mock[SpanBuilder]
    mockScope = mock[Scope]
    mockSpan = mock[Span]
    when(mockTracer.buildSpan(anyString())).thenReturn(mockSpanBuilder)
    when(mockSpanBuilder.withTag(anyString(), anyString())).thenReturn(mockSpanBuilder)
    when(mockSpanBuilder.ignoreActiveSpan()).thenReturn(mockSpanBuilder)
    when(mockSpanBuilder.start()).thenReturn(mockSpan)
    when(mockTracer.activateSpan(mockSpan)).thenReturn(mockScope)

    mockAuthRequestFactory = mock[AuthenticatedRequestFactory]
    when(mockAuthRequestFactory.authenticateRequest(any[FeedReadRequest], any[AuthenticationRequestContext]))
      .thenAnswer(AdditionalAnswers.returnsFirstArg())

    mockAtomFeedService = new MockService()

    feed = abdera.newFeed()
    feed.setId("tag:openrepose.org,2007:/feed")
    feed.setTitle("Test Title")
    feed.setSubtitle("Test Subtitle")
    feed.setUpdated(new Date())
    feed.addAuthor("Repose")
  }

  def finishSetup(entryOrder: EntryOrderType = EntryOrderType.READ): Unit = {
    val sw = new StringWriter()
    feed.writeTo(sw)

    mockAtomFeedService.requestHandler = {
      case request if request.getRequestURI.getPath == "/feed" =>
        Response(body = sw.toString.getBytes(UTF_8), contentType = "application/atom+xml")

      case _ =>
        Response(404, "Not Found".getBytes(UTF_8))
    }

    mockAtomFeedService.start()

    actorRef = TestActorRef(new FeedReader(mockAtomFeedService.getUrl + "/feed", mockHttpClientService,
      mockTracer, "", Some(mockAuthRequestFactory), 1.second, notifierProbe.ref, 5, entryOrder, "1.0"))
    notifierProbe.expectMsg(FeedReaderCreated)
  }

  test("should send lifecycle updates when the reader starts and stops") {
    finishSetup()
    actorRef.stop()
    notifierProbe.expectMsg(FeedReaderDestroyed)
  }

  test("schedule reading should schedule this feed to be read and send a lifecycle message to the notifier manager") {
    finishSetup()

    actorRef ! ScheduleReading

    assert(actorRef.underlyingActor.schedule.isDefined)
    notifierProbe.fishForMessage() {
      case FeedReaderActivated => true
      case _ => false
    }
  }

  test("stopping an active reader cancels its periodic task") {
    finishSetup()
    actorRef ! ScheduleReading
    val task = actorRef.underlyingActor.schedule.get
    actorRef.stop()
    notifierProbe.fishForMessage() {
      case FeedReaderDestroyed => true
      case _ => false
    }
    assert(task.isCancelled)
  }

  test("cancelling scheduled reading should prevent this feed from being read and send a lifecycle message to the notifier manager") {
    finishSetup()

    actorRef ! ScheduleReading
    actorRef ! CancelScheduledReading

    assert(actorRef.underlyingActor.schedule.isEmpty)
    notifierProbe.fishForMessage(hint = "feed reader deactivated") {
      case FeedReaderDeactivated => true
      case _ => false
    }
  }

  test("shares the trace ID with authentication and clears it from the actor thread") {
    finishSetup()
    var traceId: String = null
    when(mockTracer.buildSpan(anyString())).thenAnswer { _ =>
      traceId = MDC.get(TracingKey.TRACING_KEY)
      mockSpanBuilder
    }
    val previous = MDC.get(TracingKey.TRACING_KEY)

    actorRef ! ReadFeed

    val context = ArgumentCaptor.forClass(classOf[AuthenticationRequestContext])
    verify(mockAuthRequestFactory).authenticateRequest(any[FeedReadRequest], context.capture())
    assert(traceId != null)
    assert(context.getValue.getRequestId == traceId)
    assert(context.getValue.getReposeVersion == "1.0")
    assert(MDC.get(TracingKey.TRACING_KEY) == previous)
  }

  test("should start a new trace span when reading the feed") {
    finishSetup()

    actorRef ! ReadFeed

    verify(mockSpanBuilder).ignoreActiveSpan()
    verify(mockSpanBuilder).start()
    verify(mockScope).close()
  }

  test("the notifier actor should not receive a message when an old atom entry is found") {
    val entryOne = feed.addEntry()
    entryOne.setId("tag:openrepose.org,2007:/feed/entries/1")
    entryOne.setTitle("Test Title")
    entryOne.addAuthor("Repose")
    entryOne.setSummary("This is a test")
    entryOne.setContent("This is a test")
    entryOne.setUpdated(new Date())
    entryOne.setPublished(new Date())

    finishSetup()

    actorRef ! ReadFeed

    notifierProbe.expectNoMessage()
  }

  test("the notifier actor should receive a message when a new atom entry is found after initial empty feed") {
    finishSetup()

    actorRef ! ReadFeed

    val entry = feed.addEntry()
    entry.setId("tag:openrepose.org,2007:/feed/entries/1")
    entry.setTitle("Test Title")
    entry.addAuthor("Repose")
    entry.setSummary("This is a test")
    entry.setContent("This is a test")
    entry.setUpdated(new Date(System.currentTimeMillis + 60000))
    entry.setPublished(new Date(System.currentTimeMillis + 60000))

    val sw = new StringWriter()
    feed.writeTo(sw)

    mockAtomFeedService.requestHandler = {
      case request if request.getRequestURI.getPath == "/feed" =>
        Response(body = sw.toString.getBytes(UTF_8), contentType = "application/atom+xml")

      case _ =>
        Response(404, "Not Found".getBytes(UTF_8))
    }

    actorRef ! ReadFeed

    notifierProbe.expectMsgClass(classOf[Notify])
    notifierProbe.expectNoMessage()
  }

  test("the notifier actor should receive a message when a new atom entry is found after initial populated feed") {
    val entry = feed.addEntry()
    entry.setId("tag:openrepose.org,2007:/feed/entries/1")
    entry.setTitle("Test Title")
    entry.addAuthor("Repose")
    entry.setSummary("This is a test")
    entry.setContent("This is a test")
    entry.setUpdated(new Date(System.currentTimeMillis + 60000))
    entry.setPublished(new Date(System.currentTimeMillis + 60000))

    finishSetup()

    actorRef ! ReadFeed

    val entryTwo = feed.insertEntry()
    entryTwo.setId("tag:openrepose.org,2007:/feed/entries/2")
    entryTwo.setTitle("Test Title")
    entryTwo.addAuthor("Repose")
    entryTwo.setSummary("This is a test")
    entryTwo.setContent("This is a test")
    entryTwo.setUpdated(new Date(System.currentTimeMillis + 60000))
    entryTwo.setPublished(new Date(System.currentTimeMillis + 60000))

    val sw = new StringWriter()
    feed.writeTo(sw)

    mockAtomFeedService.requestHandler = {
      case request if request.getRequestURI.getPath == "/feed" =>
        Response(body = sw.toString.getBytes(UTF_8), contentType = "application/atom+xml")

      case _ =>
        Response(404, "Not Found".getBytes(UTF_8))
    }

    actorRef ! ReadFeed

    notifierProbe.expectMsgClass(classOf[Notify])
    notifierProbe.expectNoMessage()
  }

  test("the newest atom entries should come first in the list") {
    finishSetup()

    actorRef ! ReadFeed

    val oldEntry = feed.addEntry()
    oldEntry.setId("tag:openrepose.org,2007:/feed/entries/1")
    oldEntry.setTitle("Old Entry")
    oldEntry.addAuthor("Repose")
    oldEntry.setSummary("This is a test")
    oldEntry.setContent("This is a test")
    oldEntry.setUpdated(new Date(System.currentTimeMillis + 60000))
    oldEntry.setPublished(new Date(System.currentTimeMillis + 60000))

    val oesw = new StringWriter()
    oldEntry.writeTo(oesw)
    val oldEntryHash = oesw.toString.hashCode

    val newEntry = feed.insertEntry()
    newEntry.setId("tag:openrepose.org,2007:/feed/entries/2")
    newEntry.setTitle("New Entry")
    newEntry.addAuthor("Repose")
    newEntry.setSummary("This is a test")
    newEntry.setContent("This is a test")
    newEntry.setUpdated(new Date(System.currentTimeMillis + 30000))
    newEntry.setPublished(new Date(System.currentTimeMillis + 30000))

    val nesw = new StringWriter()
    newEntry.writeTo(nesw)
    val newEntryHash = nesw.toString.hashCode

    val sw = new StringWriter()
    feed.writeTo(sw)

    mockAtomFeedService.requestHandler = {
      case request if request.getRequestURI.getPath == "/feed" =>
        Response(body = sw.toString.getBytes(UTF_8), contentType = "application/atom+xml")

      case _ =>
        Response(404, "Not Found".getBytes(UTF_8))
    }

    actorRef ! ReadFeed

    val messages = notifierProbe.expectMsgAllClassOf(classOf[Notify], classOf[Notify]).toArray
    notifierProbe.expectNoMessage()
    assert(messages(0).atomEntry.hashCode == newEntryHash)
    assert(messages(1).atomEntry.hashCode == oldEntryHash)
  }

  test("the newest atom entries should come last in the list (reverse-read)") {
    finishSetup(EntryOrderType.REVERSE_READ)

    actorRef ! ReadFeed

    val oldEntry = feed.addEntry()
    oldEntry.setId("tag:openrepose.org,2007:/feed/entries/1")
    oldEntry.setTitle("Old Entry")
    oldEntry.addAuthor("Repose")
    oldEntry.setSummary("This is a test")
    oldEntry.setContent("This is a test")
    oldEntry.setUpdated(new Date(System.currentTimeMillis + 60000))
    oldEntry.setPublished(new Date(System.currentTimeMillis + 60000))

    val oesw = new StringWriter()
    oldEntry.writeTo(oesw)
    val oldEntryHash = oesw.toString.hashCode

    val newEntry = feed.insertEntry()
    newEntry.setId("tag:openrepose.org,2007:/feed/entries/2")
    newEntry.setTitle("New Entry")
    newEntry.addAuthor("Repose")
    newEntry.setSummary("This is a test")
    newEntry.setContent("This is a test")
    newEntry.setUpdated(new Date(System.currentTimeMillis + 30000))
    newEntry.setPublished(new Date(System.currentTimeMillis + 30000))

    val nesw = new StringWriter()
    newEntry.writeTo(nesw)
    val newEntryHash = nesw.toString.hashCode

    val sw = new StringWriter()
    feed.writeTo(sw)

    mockAtomFeedService.requestHandler = {
      case request if request.getRequestURI.getPath == "/feed" =>
        Response(body = sw.toString.getBytes(UTF_8), contentType = "application/atom+xml")

      case _ =>
        Response(404, "Not Found".getBytes(UTF_8))
    }

    actorRef ! ReadFeed

    val messages = notifierProbe.expectMsgAllClassOf(classOf[Notify], classOf[Notify]).toArray
    notifierProbe.expectNoMessage()
    assert(messages(0).atomEntry.hashCode == oldEntryHash)
    assert(messages(1).atomEntry.hashCode == newEntryHash)
  }
}
