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
import java.util.concurrent.atomic.AtomicReference

import com.typesafe.scalalogging.StrictLogging
import jakarta.inject.{Inject, Named}
import javax.management.ObjectName
import org.openrepose.commons.config.manager.UpdateListener
import org.openrepose.core.container.config.ContainerConfiguration
import org.openrepose.core.services.config.ConfigurationService
import org.openrepose.core.spring.CoreSpringProvider
import org.openrepose.core.systemmodel.config.SystemModel
import org.openrepose.nodeservice.containerconfiguration.ContainerConfigurationService
import org.openrepose.valve.jetty.{HttpLoggingServiceChannelListener, HttpLoggingServiceRequestLog, ReposeJettyServer}
import org.openrepose.valve.jmx.{ValvePortMXBean, ValvePortMXBeanImpl}
import org.springframework.beans.factory.DisposableBean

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

  private val currentContainerConfig = new AtomicReference[ContainerConfiguration]()
  private val currentSystemModel = new AtomicReference[SystemModel]()

  private val localAddresses: Set[InetAddress] = {
    import scala.jdk.CollectionConverters._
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

    def updateNodes(): Unit = {
      logger.debug("Updating nodes")
      val systemModel = currentSystemModel.get
      val containerConfig = currentContainerConfig.get

      if (systemModel != null && containerConfig != null) {
        def isLocal(host: String): Boolean = {
          try {
            localAddresses.contains(InetAddress.getByName(host))
          } catch {
            case _: UnknownHostException => false
          }
        }

        case class ConfiguredNode(nodeId: String, httpPort: Option[Int], httpsPort: Option[Int])
        def configured(node: ReposeJettyServer): ConfiguredNode =
          ConfiguredNode(node.nodeId, node.httpPort, node.httpsPort)

        import scala.jdk.CollectionConverters._
        val localNodes = systemModel.getNodes.getNode.asScala.iterator
          .filter(node => isLocal(node.getHostname))
          .map(node => ConfiguredNode(node.getId, Option.when(node.getHttpPort != 0)(node.getHttpPort),
            Option.when(node.getHttpsPort != 0)(node.getHttpsPort))).toList

        if (localNodes.isEmpty) {
          logger.error("No local nodes found in system-model, exiting Valve")
          runLatch.countDown()
        } else {
          nodeModificationLock.synchronized {
            // A change of either port stops the old node and starts its replacement.
            val desired = localNodes.toSet
            val running = activeNodes.map(configured)
            val stopList = activeNodes.filterNot(node => desired.contains(configured(node)))
            val startList = localNodes.filterNot(running)
            logger.debug("Nodes to stop: {}", stopList.map(configured))
            logger.debug("Nodes to start: {}", startList)

            activeNodes = activeNodes -- stopList
            stopList.foreach { node =>
              valvePortMXBean.foreach(_.removeNode(node.nodeId))
              node.shutdown()
            }

            activeNodes = activeNodes ++ startList.flatMap { n =>
              val nodeContext = CoreSpringProvider.getInstance().getNodeContext(n.nodeId)
              val containerConfigurationService = nodeContext.getBean(classOf[ContainerConfigurationService])
              val deploymentConfiguration = containerConfigurationService.getDeploymentConfiguration
              val sslConfig = Option(deploymentConfiguration.getSslConfiguration)
              val idleTimeout = Option(deploymentConfiguration.getIdleTimeout)
              val node = new ReposeJettyServer(nodeContext, n.nodeId, n.httpPort, n.httpsPort, sslConfig,
                idleTimeout, httpLoggingServiceChannelListener, httpLoggingServiceRequestLog, testMode)
              try {
                node.start()
                valvePortMXBean.foreach(_.addNode(n.nodeId, node))
                Some(node)
              } catch {
                case e: Exception =>
                  node.shutdown()
                  logger.error(s"Unable to start Repose node ${node.nodeId}", e)
                  None
              }
            }

            if (activeNodes.isEmpty) {
              logger.error("No local nodes started, exiting Valve")
              runLatch.countDown()
            }
            logger.debug("Current running nodes: {}", activeNodes.map(configured))
          }
        }
      }
    }

    val containerConfigListener = new UpdateListener[ContainerConfiguration] {
      override def configurationUpdated(configurationObject: ContainerConfiguration): Unit = {
        currentContainerConfig.set(configurationObject)

        nodeModificationLock.synchronized {
          activeNodes = activeNodes.map { node =>
            val replacement = node.restart()
            replacement.start()
            valvePortMXBean.foreach(_.replaceNode(node.nodeId, replacement))
            replacement
          }
        }
        // The system model may have arrived before the first container configuration.
        updateNodes()
      }

      override def isInitialized: Boolean = currentContainerConfig.get != null
    }

    val systemModelConfigListener = new UpdateListener[SystemModel] {
      override def configurationUpdated(configurationObject: SystemModel): Unit = {
        currentSystemModel.set(configurationObject)
        updateNodes()
      }

      override def isInitialized: Boolean = currentSystemModel.get != null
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
