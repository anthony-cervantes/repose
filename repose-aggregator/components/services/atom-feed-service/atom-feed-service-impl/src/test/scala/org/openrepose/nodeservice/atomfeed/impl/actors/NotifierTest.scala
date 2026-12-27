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

import org.apache.pekko.actor.{ActorRef, ActorSystem}
import org.apache.pekko.testkit.{TestKit, TestProbe}
import org.junit.runner.RunWith
import org.openrepose.nodeservice.atomfeed.LifecycleEvents.{LISTENER_REGISTERED, LISTENER_UNREGISTERED}
import org.openrepose.nodeservice.atomfeed.impl.AtomFeedTestKit
import org.openrepose.nodeservice.atomfeed.impl.actors.Notifier.NotifyListener
import org.scalatest.funsuite.AnyFunSuiteLike
import org.scalatestplus.junit.JUnitRunner

@RunWith(classOf[JUnitRunner])
class NotifierTest extends TestKit(ActorSystem("TestNotifier")) with AnyFunSuiteLike with AtomFeedTestKit {
  private def registered(): (ActorRef, TestProbe) = {
    val listener = new Listener
    val notifier = system.actorOf(Notifier.props(listener))
    listener.events.expectMsg(LISTENER_REGISTERED)
    (notifier, listener.events)
  }

  test("a registered listener is notified on listener registration completion") {
    val (notifier, events) = registered()
    system.stop(notifier)
    events.expectMsg(LISTENER_UNREGISTERED)
  }

  test("a registered listener is notified on listener unregistration completion") {
    val (notifier, events) = registered()
    val watcher = TestProbe()
    watcher.watch(notifier)
    system.stop(notifier)
    events.expectMsg(LISTENER_UNREGISTERED)
    watcher.expectTerminated(notifier)
  }

  test("a registered listener is notified of new entries exactly once") {
    val (notifier, events) = registered()
    notifier ! NotifyListener("test-entry")
    events.expectMsg("test-entry")
    system.stop(notifier)
    events.expectMsg(LISTENER_UNREGISTERED)
  }

  lifecycleEvents.foreach { case (name, message, expected) =>
    test(s"a registered listener is notified on feed $name") {
      val (notifier, events) = registered()
      notifier ! message
      events.expectMsg(expected)
      system.stop(notifier)
      events.expectMsg(LISTENER_UNREGISTERED)
    }
  }
}
