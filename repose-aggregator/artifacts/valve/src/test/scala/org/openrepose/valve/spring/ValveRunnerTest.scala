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
package org.openrepose.valve.spring

import java.lang.management.ManagementFactory
import java.net.URL
import javax.management.{JMX, ObjectName}

import org.junit.runner.RunWith
import org.mockito.ArgumentCaptor
import org.mockito.ArgumentMatchers.{any, eq => matches}
import org.mockito.Mockito.{mock, timeout, verify}
import org.openrepose.commons.config.manager.UpdateListener
import org.openrepose.core.services.config.ConfigurationService
import org.openrepose.core.container.config.ContainerConfiguration
import org.openrepose.core.systemmodel.config.SystemModel
import org.openrepose.valve.ValveSpringContext
import org.openrepose.valve.jetty.ReposeJettyServer
import org.openrepose.valve.jmx.ValvePortMXBean
import org.scalatest.funspec.AnyFunSpec
import org.scalatest.matchers.should.Matchers
import org.scalatestplus.junit.JUnitRunner

import scala.concurrent.ExecutionContext.Implicits.global
import scala.concurrent.duration._
import scala.concurrent.{Await, Future}

@RunWith(classOf[JUnitRunner])
class ValveRunnerTest extends ValveRunnerSpec(testMode = false)

@RunWith(classOf[JUnitRunner])
class ValveTestModeRunnerTest extends ValveRunnerSpec(testMode = true)

abstract class ValveRunnerSpec(testMode: Boolean) extends AnyFunSpec with Matchers with ValveSpringContext {
  private val mbs = ManagementFactory.getPlatformMBeanServer
  private val beanName = new ObjectName(ValvePortMXBean.OBJECT_NAME)

  private class Fixture {
    private val service = mock(classOf[ConfigurationService])
    private val runner = new ValveRunner(service, null, null)
    val result: Future[Int] = Future(runner.run(testMode))
    private lazy val container = listener("container.cfg.xml", classOf[ContainerConfiguration])
    private lazy val model = listener("system-model.cfg.xml", classOf[SystemModel])
    private lazy val ports = JMX.newMBeanProxy(mbs, beanName, classOf[ValvePortMXBean])

    private def listener[T](name: String, configType: Class[T]): UpdateListener[T] = {
      val registered = ArgumentCaptor.forClass(classOf[UpdateListener[T]])
      verify(service, timeout(10000)).subscribeTo(matches(name), any[URL], registered.capture(), matches(configType))
      registered.getValue
    }

    def awaitRegistration(): Unit = {
      container.isInitialized shouldBe false
      model.isInitialized shouldBe false
      mbs.isRegistered(beanName) shouldBe testMode
      result.isCompleted shouldBe false
      runner.getActiveNodes shouldBe empty
    }

    def configureContainer(idleTimeout: Long = 30000L): Unit = {
      val config = Marshaller.containerConfig("/valveTesting/without-keystore.cfg.xml")
      config.getDeploymentConfig.setIdleTimeout(idleTimeout)
      container.configurationUpdated(config)
      container.isInitialized shouldBe true
    }

    def configureNodes(resource: String, https: Boolean = false): Unit = {
      val systemModel = Marshaller.systemModel(s"/valveTesting/$resource.cfg.xml")
      if (https) systemModel.getNodes.getNode.get(0).setHttpsPort(10236)
      model.configurationUpdated(systemModel)
      model.isInitialized shouldBe true
    }

    def nodes: Map[String, ReposeJettyServer] = {
      val active = runner.getActiveNodes
      val byId = active.map(node => node.nodeId -> node).toMap
      byId.size shouldBe active.size
      active.foreach { node =>
        node.runningHttpPort should be > 0
        if (testMode) {
          ports.getPort(node.nodeId) shouldBe node.runningHttpPort
          node.httpPort should not be Some(node.runningHttpPort)
        } else {
          node.httpPort shouldBe Some(node.runningHttpPort)
        }
      }
      byId
    }

    def assertAbsent(id: String): Unit = {
      nodes.contains(id) shouldBe false
      if (testMode) ports.getPort(id) shouldBe 0
    }

    def stop(): Unit = {
      runner.destroy()
      Await.result(result, 5.seconds) shouldBe 0
      verify(service).unsubscribeFrom("system-model.cfg.xml", model)
      verify(service).unsubscribeFrom("container.cfg.xml", container)
      runner.getActiveNodes shouldBe empty
      mbs.isRegistered(beanName) shouldBe false
    }
  }

  private def withRunner(check: Fixture => Unit): Unit = {
    val fixture = new Fixture
    try {
      fixture.awaitRegistration()
      check(fixture)
    } finally {
      fixture.stop()
    }
  }

  private val first = "repose_node1"
  private val second = "repose_node2"
  private val third = "repose_node3"

  describe("Valve startup") {
    it("blocks until shutdown if no configuration arrives") {
      withRunner(_.result.isCompleted shouldBe false)
    }

    it("waits for a system model when the container configuration arrives first") {
      withRunner { f =>
        f.configureContainer()
        f.nodes shouldBe empty
        f.assertAbsent(first)
        f.configureNodes("1node/system-model-1")
        f.nodes.keySet shouldBe Set(first)
      }
    }

    it("waits for a container configuration when the system model arrives first") {
      withRunner { f =>
        f.configureNodes("1node/system-model-1")
        f.nodes shouldBe empty
        f.assertAbsent(first)
        f.configureContainer()
        f.nodes.keySet shouldBe Set(first)
      }
    }

    it("skips a node with no TLS configuration without losing other listeners") {
      withRunner { f =>
        f.configureContainer()
        f.configureNodes("2node/system-model-2", https = true)
        f.nodes.keySet shouldBe Set(second)
        f.assertAbsent(first)
      }
    }

    it("shuts down when the model has no local nodes") {
      withRunner { f =>
        f.configureContainer()
        f.configureNodes("0node/system-model-0")
        Await.result(f.result, 5.seconds) shouldBe 0
        f.nodes shouldBe empty
        mbs.isRegistered(beanName) shouldBe false
      }
    }
  }

  Seq(1, 2).foreach { count =>
    describe(s"With $count local node(s)") {
      val model = s"${count}node/system-model-$count"
      val ids = if (count == 1) Set(first) else Set(first, second)

      it("restarts every node when the container configuration changes") {
        withRunner { f =>
          f.configureContainer()
          f.configureNodes(model)
          val before = f.nodes
          before.keySet shouldBe ids

          f.configureContainer(idleTimeout = 12345L)
          val after = f.nodes
          after.keySet shouldBe ids
          after.values.map(_.runningHttpPort).toSet.size shouldBe count
          ids.foreach { id =>
            val previous = before(id)
            val replacement = after(id)
            replacement should not be previous
            previous.nodeContext.isActive shouldBe false
            previous.appContext.isActive shouldBe false
            previous.server.isRunning shouldBe false
            replacement.nodeContext.isActive shouldBe true
            replacement.appContext.isActive shouldBe true
            replacement.server.isRunning shouldBe true
            replacement.httpConnector.get.getIdleTimeout shouldBe 12345L
          }
        }
      }

      it("preserves nodes and ports when the system model is unchanged") {
        withRunner { f =>
          f.configureContainer()
          f.configureNodes(model)
          val before = f.nodes
          before.keySet shouldBe ids
          val ports = before.values.map(_.runningHttpPort).toSet

          f.configureNodes(model)
          f.nodes shouldBe before
          f.nodes.values.map(_.runningHttpPort).toSet shouldBe ports
        }
      }
    }
  }

  it("replaces a node when its configured port changes") {
    withRunner { f =>
      f.configureContainer()
      f.configureNodes("1node/system-model-1")
      val original = f.nodes(first)
      original.httpPort shouldBe Some(10234)

      f.configureNodes("1node/change-node-1-port")
      f.nodes.keySet shouldBe Set(first)
      f.nodes(first) should not be original
      f.nodes(first).httpPort shouldBe Some(10235)
    }
  }

  it("unregisters a renamed node") {
    withRunner { f =>
      f.configureContainer()
      f.configureNodes("1node/system-model-1")
      val original = f.nodes(first)

      f.configureNodes("1node/change-node-1")
      f.nodes.keySet shouldBe Set("le_repose_node")
      f.nodes("le_repose_node") should not be original
      f.assertAbsent(first)
    }
  }

  it("restarts only the changed node") {
    withRunner { f =>
      f.configureContainer()
      f.configureNodes("2node/system-model-2")
      val before = f.nodes
      val port = before(first).runningHttpPort

      f.configureNodes("2node/change-node-2")
      f.nodes.keySet shouldBe Set(first, "le_changed_node")
      f.nodes(first) shouldBe before(first)
      f.nodes(first).runningHttpPort shouldBe port
      f.nodes("le_changed_node") should not be before(second)
      f.assertAbsent(second)
    }
  }

  it("stops removed nodes") {
    withRunner { f =>
      f.configureContainer()
      f.configureNodes("2node/system-model-2")
      val before = f.nodes
      before.keySet shouldBe Set(first, second)
      f.configureNodes("2node/remove-node-2")
      f.nodes shouldBe (before - second)
      f.assertAbsent(second)
    }
  }

  it("starts added nodes and preserves existing nodes") {
    withRunner { f =>
      f.configureContainer()
      f.configureNodes("2node/system-model-2")
      val before = f.nodes
      before.keySet shouldBe Set(first, second)
      f.assertAbsent(third)

      f.configureNodes("2node/add-node-3")
      f.nodes.keySet shouldBe Set(first, second, third)
      (f.nodes - third) shouldBe before
    }
  }
}
