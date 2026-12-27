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

import org.apache.logging.log4j.LogManager
import org.apache.logging.log4j.core.LoggerContext
import org.apache.logging.log4j.core.test.appender.ListAppender
import org.apache.pekko.actor.{ActorRef, ActorSystem}
import org.apache.pekko.testkit.{TestActorRef, TestKit, TestProbe}
import org.junit.runner.RunWith
import org.openrepose.nodeservice.atomfeed.LifecycleEvents.{LISTENER_REGISTERED, LISTENER_UNREGISTERED}
import org.openrepose.nodeservice.atomfeed.impl.AtomFeedTestKit
import org.openrepose.nodeservice.atomfeed.impl.actors.FeedReader.{CancelScheduledReading, ScheduleReading}
import org.openrepose.nodeservice.atomfeed.impl.actors.NotifierManager._
import org.scalatest.BeforeAndAfterEach
import org.scalatest.funsuite.AnyFunSuiteLike
import org.scalatest.matchers.should.Matchers
import org.scalatestplus.junit.JUnitRunner

import scala.jdk.CollectionConverters._

@RunWith(classOf[JUnitRunner])
class NotifierManagerTest extends TestKit(ActorSystem("TestNotifierManager"))
  with AnyFunSuiteLike with BeforeAndAfterEach with Matchers with AtomFeedTestKit {

  private val ctx = LogManager.getContext(false).asInstanceOf[LoggerContext]
  private val appender = ctx.getConfiguration.getAppender("serviceList").asInstanceOf[ListAppender]
  private var manager: TestActorRef[NotifierManager] = _
  private var reader: TestProbe = _

  override protected def beforeEach(): Unit = {
    super.beforeEach()
    appender.clear()
    reader = TestProbe()
    manager = TestActorRef[NotifierManager]
  }

  override protected def afterEach(): Unit = {
    try manager.stop()
    finally super.afterEach()
  }

  private def add(id: String = "test-id"): Listener = {
    val listener = new Listener
    manager ! AddNotifier(id, listener)
    listener.events.expectMsg(LISTENER_REGISTERED)
    listener
  }

  private def logged(message: String): Boolean =
    appender.getEvents.asScala.exists(_.getMessage.getFormattedMessage.contains(message))

  test("a feed reader will be scheduled once bound if there is at least one listener registered and the service is enabled") {
    manager ! ServiceEnabled
    add()
    manager ! BindFeedReader(reader.ref)
    reader.expectMsg(ScheduleReading)
  }

  test("a late shutdown from the previous reader cannot detach its replacement") {
    val next = TestProbe()
    manager ! BindFeedReader(reader.ref)
    manager ! BindFeedReader(next.ref)
    manager.tell(Notifier.FeedReaderDestroyed, reader.ref)
    manager ! ServiceEnabled
    add()
    next.expectMsg(ScheduleReading)
  }

  test("adding a notifier creates a child actor and logs") {
    add()
    manager.getSingleChild("test-idNotifier") shouldBe an[ActorRef]
    logged("Registered a listener with id: test-id") shouldBe true
  }

  test("adding the first notifier for a feed schedules reading if the service is enabled") {
    manager ! ServiceEnabled
    manager ! BindFeedReader(reader.ref)
    add()
    reader.expectMsg(ScheduleReading)
  }

  test("removing a registered notifier terminates it and logs") {
    val listener = add()
    manager ! RemoveNotifier("test-id")
    listener.events.expectMsg(LISTENER_UNREGISTERED)
    logged("Unregistered a listener with id: test-id") shouldBe true
  }

  test("removing the last registered notifier cancels the feed reader schedule") {
    manager ! BindFeedReader(reader.ref)
    manager ! ServiceEnabled
    add()
    reader.expectMsg(ScheduleReading)
    manager ! RemoveNotifier("test-id")
    reader.expectMsg(CancelScheduledReading)
  }

  test("all notifiers for a feed should be notified of an update") {
    val listeners = List(add("one"), add("two"))
    manager ! Notify("test-entry")
    listeners.foreach(_.events.expectMsg("test-entry"))
  }

  test("a removed notifier should not be notified of an update") {
    val removed = add("one")
    val active = add("two")
    manager ! RemoveNotifier("one")
    removed.events.expectMsg(LISTENER_UNREGISTERED)
    manager ! Notify("test-entry")
    active.events.expectMsg("test-entry")
    removed.events.expectNoMessage()
  }

  test("should schedule feed readers when the service is enabled if any notifiers are registered") {
    manager ! BindFeedReader(reader.ref)
    add()
    manager ! ServiceEnabled
    reader.expectMsg(ScheduleReading)
  }

  test("should not schedule feed readers when the service is enabled if no notifiers are registered") {
    manager ! BindFeedReader(reader.ref)
    manager ! ServiceEnabled
    reader.expectNoMessage()
  }

  test("should cancel feed reader schedules when the service is disabled") {
    manager ! BindFeedReader(reader.ref)
    manager ! ServiceDisabled
    reader.expectMsg(CancelScheduledReading)
  }

  lifecycleEvents.foreach { case (name, message, expected) =>
    test(s"should notify all registered notifiers of feed reader $name") {
      val listeners = List(add("one"), add("two"))
      manager ! message
      listeners.foreach(_.events.expectMsg(expected))
    }
  }
}
