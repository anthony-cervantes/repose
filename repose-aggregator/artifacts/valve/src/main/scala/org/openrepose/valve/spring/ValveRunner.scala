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
import java.net.{InetAddress, NetworkInterface, UnknownHostException}
import java.util.concurrent.CountDownLatch

import com.typesafe.scalalogging.StrictLogging
import jakarta.inject.{Inject, Named}
import javax.management.ObjectName
import org.openrepose.commons.config.manager.UpdateListener
import org.openrepose.core.container.config.ContainerConfiguration
import org.openrepose.core.services.config.ConfigurationService
import org.openrepose.core.spring.CoreSpringProvider
import org.openrepose.core.systemmodel.config.SystemModel
import org.openrepose.valve.jetty.{HttpLoggingServiceChannelListener, HttpLoggingServiceRequestLog, ReposeJettyServer}
import org.openrepose.valve.jmx.{ValvePortMXBean, ValvePortMXBeanImpl}
import org.springframework.beans.factory.DisposableBean

import scala.jdk.CollectionConverters._
import scala.util.control.NonFatal

/**
 * A singleton that's spring aware because of the services it needs to use.
 */
@Named
class ValveRunner @Inject()(
                             configService: ConfigurationService,
                             httpLoggingServiceChannelListener: HttpLoggingServiceChannelListener,
                             httpLoggingServiceRequestLog: HttpLoggingServiceRequestLog
                             ) extends DisposableBean with StrictLogging {

  private val systemModelXsdURL = getClass.getResource("/META-INF/schema/system-model/system-model.xsd")
  private val containerXsdUrl = getClass.getResource("/META-INF/schema/container/container-configuration.xsd")

  private val runLatch = new CountDownLatch(1)

  private var activeNodes = Set[ReposeJettyServer]()
  private val nodeModificationLock = new Object()

  private val localAddresses: Set[InetAddress] = {
    NetworkInterface.getNetworkInterfaces.asScala.flatMap(_.getInetAddresses.asScala).toSet
  }

  def getActiveNodes: Set[ReposeJettyServer] = nodeModificationLock.synchronized(activeNodes)

  /** Block until shutdown. In test mode Jetty picks free ports and reports them over JMX. */
  def run(testMode: Boolean = false): Int = {
    val beanName = new ObjectName(ValvePortMXBean.OBJECT_NAME)
    val valvePortMXBean = Option.when(testMode) {
      logger.debug("Registering Valve port MBean")
      val mbs = ManagementFactory.getPlatformMBeanServer
      val valvePortMBean = new ValvePortMXBeanImpl()
      mbs.registerMBean(valvePortMBean, beanName)
      valvePortMBean
    }

    case class ConfiguredNode(nodeId: String, httpPort: Option[Int], httpsPort: Option[Int])

    def configured(node: ReposeJettyServer): ConfiguredNode =
      ConfiguredNode(node.nodeId, node.httpPort, node.httpsPort)

    def isLocal(host: String): Boolean = {
      try localAddresses.contains(InetAddress.getByName(host))
      catch { case _: UnknownHostException => false }
    }

    var currentContainer = Option.empty[ContainerConfiguration]
    var currentModel = Option.empty[SystemModel]

    // Each configuration callback holds nodeModificationLock. A container change
    // replaces all nodes, including their Spring contexts and connector settings.
    def updateNodes(restartAll: Boolean): Unit = {
      for {
        model <- currentModel
        container <- currentContainer
        if runLatch.getCount > 0
      } {
        val localNodes = model.getNodes.getNode.asScala.iterator
          .filter(node => isLocal(node.getHostname))
          .map(node => ConfiguredNode(node.getId, Option.when(node.getHttpPort != 0)(node.getHttpPort),
            Option.when(node.getHttpsPort != 0)(node.getHttpsPort))).toList

        val desired = localNodes.toSet
        val (keep, stop) = activeNodes.partition(node => !restartAll && desired.contains(configured(node)))
        activeNodes = keep
        stop.foreach { node =>
          valvePortMXBean.foreach(_.removeNode(node.nodeId))
          node.shutdown()
        }

        val settings = container.getDeploymentConfig
        val ssl = Option(settings.getSslConfiguration)
        val idleTimeout = Some(settings.getIdleTimeout)
        localNodes.filterNot(keep.map(configured)).foreach { n =>
          val context = CoreSpringProvider.getInstance().getNodeContext(n.nodeId)
          var created = Option.empty[ReposeJettyServer]
          try {
            val node = new ReposeJettyServer(context, n.nodeId, n.httpPort, n.httpsPort, ssl, idleTimeout,
              httpLoggingServiceChannelListener, httpLoggingServiceRequestLog, testMode)
            created = Some(node)
            node.start()
            valvePortMXBean.foreach(_.addNode(n.nodeId, node))
            activeNodes += node
          } catch {
            case NonFatal(error) =>
              created.fold(context.close())(_.shutdown())
              logger.error(s"Unable to start Repose node ${n.nodeId}", error)
          }
        }

        if (activeNodes.isEmpty) {
          logger.error("No local nodes started, exiting Valve")
          runLatch.countDown()
        }
        logger.debug("Current running nodes: {}", activeNodes.map(configured))
      }
    }

    val containerConfigListener = new UpdateListener[ContainerConfiguration] {
      override def configurationUpdated(config: ContainerConfiguration): Unit = nodeModificationLock.synchronized {
        currentContainer = Some(config)
        updateNodes(restartAll = true)
      }

      override def isInitialized: Boolean = nodeModificationLock.synchronized(currentContainer.isDefined)
    }

    val systemModelConfigListener = new UpdateListener[SystemModel] {
      override def configurationUpdated(model: SystemModel): Unit = nodeModificationLock.synchronized {
        currentModel = Some(model)
        updateNodes(restartAll = false)
      }

      override def isInitialized: Boolean = nodeModificationLock.synchronized(currentModel.isDefined)
    }

    try {
      configService.subscribeTo("container.cfg.xml", containerXsdUrl, containerConfigListener, classOf[ContainerConfiguration])
      try {
        configService.subscribeTo("system-model.cfg.xml", systemModelXsdURL, systemModelConfigListener, classOf[SystemModel])
        try {
          runLatch.await()
        } finally {
          configService.unsubscribeFrom("system-model.cfg.xml", systemModelConfigListener)
        }
      } finally {
        configService.unsubscribeFrom("container.cfg.xml", containerConfigListener)
      }
    } finally {
      valvePortMXBean.foreach(_ => ManagementFactory.getPlatformMBeanServer.unregisterMBean(beanName))
      nodeModificationLock.synchronized {
        activeNodes.foreach(_.shutdown())
        activeNodes = Set.empty
      }
    }
    0
  }

  override def destroy(): Unit = runLatch.countDown()
}
