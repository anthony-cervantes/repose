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

import java.net.URL

import io.opentracing.Tracer
import org.apache.logging.log4j.LogManager
import org.apache.logging.log4j.core.LoggerContext
import org.apache.logging.log4j.core.test.appender.ListAppender
import org.apache.pekko.actor.ActorSystem
import org.apache.pekko.testkit.TestKit
import org.junit.runner.RunWith
import org.mockito.ArgumentCaptor
import org.mockito.ArgumentMatchers.{eq => isEq, _}
import org.mockito.Mockito.{reset, verify}
import org.openrepose.commons.config.manager.UpdateListener
import org.openrepose.core.services.config.ConfigurationService
import org.openrepose.core.services.httpclient.HttpClientService
import org.openrepose.core.systemmodel.config.SystemModel
import org.openrepose.docs.repose.atom_feed_service.v1.{AtomFeedConfigType, AtomFeedServiceConfigType}
import org.openrepose.nodeservice.atomfeed.LifecycleEvents.{FEED_CREATED, FEED_DESTROYED, LISTENER_REGISTERED, LISTENER_UNREGISTERED}
import org.scalatest.funspec.AnyFunSpecLike
import org.scalatest.matchers.should.Matchers
import org.scalatestplus.junit.JUnitRunner
import org.scalatestplus.mockito.MockitoSugar

import scala.concurrent.duration._
import scala.jdk.CollectionConverters._

@RunWith(classOf[JUnitRunner])
class AtomFeedServiceImplTest extends TestKit(ActorSystem("TestAtomFeedService")) with AnyFunSpecLike with Matchers with MockitoSugar with AtomFeedTestKit {
  private val ctx = LogManager.getContext(false).asInstanceOf[LoggerContext]
  private val appender = ctx.getConfiguration.getAppender("serviceList").asInstanceOf[ListAppender]
  private val config = mock[ConfigurationService]

  private def withService(check: AtomFeedServiceImpl => Unit): Unit = {
    reset(config)
    appender.clear()
    val service = new AtomFeedServiceImpl("1.0", "nodeId", mock[HttpClientService], config, mock[Tracer])
    try check(service)
    finally service.destroy()
  }

  private def logged(message: String): Boolean =
    appender.getEvents.asScala.exists(_.getMessage.getFormattedMessage.contains(message))

  describe("init") {
    it("should register configuration listeners") {
      withService(_.init())
      verify(config).subscribeTo(isEq("system-model.cfg.xml"), any[UpdateListener[SystemModel]](), isA(classOf[Class[SystemModel]]))
      verify(config).subscribeTo(isEq("atom-feed-service.cfg.xml"), any[URL](),
        isA(classOf[UpdateListener[AtomFeedServiceConfigType]]), isA(classOf[Class[AtomFeedServiceConfigType]]))
    }
  }

  describe("destroy") {
    it("should unregister configuration listeners") {
      withService(_.init())
      verify(config).unsubscribeFrom(isEq("atom-feed-service.cfg.xml"), isA(classOf[UpdateListener[_]]))
      verify(config).unsubscribeFrom(isEq("system-model.cfg.xml"), isA(classOf[UpdateListener[_]]))
    }
  }

  describe("registerListener") {
    it("should register a notifier with a notifier manager") {
      withService { service =>
        val first = new Listener
        val second = new Listener
        val firstId = service.registerListener("feedId", first)
        val secondId = service.registerListener("feedIdTwo", second)
        firstId should not be empty
        secondId should not be empty
        firstId should not equal secondId
        first.events.expectMsg(LISTENER_REGISTERED)
        second.events.expectMsg(LISTENER_REGISTERED)
      }
    }
  }

  describe("configuration updates") {
    it("keeps unchanged readers and reconnects listeners when their feed returns") {
      withService { service =>
        service.init()
        val updates = ArgumentCaptor.forClass(classOf[UpdateListener[AtomFeedServiceConfigType]])
        verify(config).subscribeTo(isEq("atom-feed-service.cfg.xml"), any[URL](),
          updates.capture(), isEq(classOf[AtomFeedServiceConfigType]))
        val listener = new Listener
        val id = service.registerListener("updates", listener)
        listener.events.expectMsg(LISTENER_REGISTERED)

        def configFor(feedId: String) = {
          val feed = new AtomFeedConfigType()
          feed.setId(feedId)
          feed.setUri("http://localhost/feed")
          val result = new AtomFeedServiceConfigType()
          result.getFeed.add(feed)
          result
        }

        val callback = updates.getValue
        callback.configurationUpdated(configFor("updates"))
        listener.events.expectMsg(10.seconds, FEED_CREATED)
        callback.configurationUpdated(configFor("updates"))
        listener.events.expectNoMessage()
        callback.configurationUpdated(configFor("other"))
        listener.events.expectMsg(10.seconds, FEED_DESTROYED)
        callback.configurationUpdated(configFor("updates"))
        listener.events.expectMsg(10.seconds, FEED_CREATED)

        service.unregisterListener(id)
        listener.events.expectMsg(LISTENER_UNREGISTERED)
      }
    }
  }

  describe("unregisterListener") {
    it("should unregister a listener when passed a valid listener ID") {
      withService { service =>
        val listener = new Listener
        val id = service.registerListener("feedId", listener)
        listener.events.expectMsg(LISTENER_REGISTERED)
        service.unregisterListener(id)
        listener.events.expectMsg(LISTENER_UNREGISTERED)
        logged(s"Listener not registered: $id") shouldBe false
        service.unregisterListener(id)
        logged(s"Listener not registered: $id") shouldBe true
      }
    }

    it("should report if a listener ID is not registered") {
      withService(_.unregisterListener("notRegisteredFeedId"))
      logged("Attempting to unregister") shouldBe true
      logged("Listener not registered: notRegisteredFeedId") shouldBe true
    }
  }
}
