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
package org.openrepose.valve.jetty

import java.util

import com.typesafe.config.ConfigFactory
import jakarta.servlet.http.HttpServlet
import jakarta.servlet.{DispatcherType, Filter}
import org.eclipse.jetty.http.HttpCompliance.RFC7230_LEGACY
import org.eclipse.jetty.http.UriCompliance
import org.eclipse.jetty.server._
import org.eclipse.jetty.server.handler.ErrorHandler
import org.eclipse.jetty.ee11.servlet.{FilterHolder, ServletContextHandler, ServletHolder}
import org.eclipse.jetty.util.ssl.SslContextFactory
import org.eclipse.jetty.util.Callback
import org.openrepose.commons.utils.io.FileUtilities
import org.openrepose.core.container.config.SslConfiguration
import org.openrepose.core.spring.{CoreSpringProvider, ReposeSpringProperties}
import org.springframework.context.annotation.AnnotationConfigApplicationContext
import org.springframework.context.support.{AbstractApplicationContext, PropertySourcesPlaceholderConfigurer}

/**
  * Each jetty server starts here. These are the unique things that identify a jetty.
  * A single jetty can listen on both an HTTP port and an HTTPS port. In theory, a single jetty could listen on many
  * ports, and just have many connectors. A nodeID is all that is needed to figure out what jetty it is.
  * It will fail to build if there's no SSL configuration
  *
  * @param nodeContext  Repose Application Context
  * @param nodeId       Repose Node ID
  * @param httpPort     The port to listen on for HTTP traffic
  * @param httpsPort    The port to listen on for HTTPS traffic
  * @param sslConfig    The SSL Configuration to use
  * @param idleTimeout  The time in milliseconds that the connection can be idle before it is closed.
  * @param testMode     Let Jetty assign available ports during tests.
  */
class ReposeJettyServer(val nodeContext: AbstractApplicationContext,
                        val nodeId: String,
                        val httpPort: Option[Int],
                        val httpsPort: Option[Int],
                        sslConfig: Option[SslConfiguration],
                        idleTimeout: Option[Long],
                        httpChannelListener: HttpLoggingServiceChannelListener,
                        requestLog: RequestLog,
                        testMode: Boolean = false) {

  import ReposeJettyServer._

  val config = ConfigFactory.load("springConfiguration.conf")

  val appContext = new AnnotationConfigApplicationContext()

  val coreSpringProvider = CoreSpringProvider.getInstance()

  // Each application context needs a placeholder configurer for @Value injection.
  val propConfig = new PropertySourcesPlaceholderConfigurer()
  propConfig.setEnvironment(appContext.getEnvironment)
  appContext.addBeanFactoryPostProcessor(propConfig)

  appContext.setParent(nodeContext)
  appContext.scan(config.getString("powerFilterSpringContextPath"))
  appContext.refresh()

  val (httpConnector: Option[ServerConnector], httpsConnector: Option[ServerConnector], server: Server) = {
    val s = new Server()

    def configure(connector: ServerConnector, port: Int): ServerConnector = {
      val http = connector.getConnectionFactory(classOf[HttpConnectionFactory]).getHttpConfiguration
      // Both transports support mixed-case methods and encoded path separators.
      http.setHttpCompliance(RFC7230_LEGACY)
      http.setUriCompliance(UriCompliance.DEFAULT.`with`("REPOSE", UriCompliance.Violation.AMBIGUOUS_PATH_SEPARATOR))
      connector.setPort(if (testMode) 0 else port)
      idleTimeout.foreach(connector.setIdleTimeout)
      connector
    }

    val httpConnector = httpPort.map { port =>
      val factory = new LegacyMonitorHttpConnectionFactory()
      factory.getHttpConfiguration.setSendServerVersion(false)
      configure(new ServerConnector(s, factory), port)
    }

    val httpsConnector = httpsPort.map { port =>
      val ssl = sslConfig.getOrElse {
        throw ServerInitializationException("HTTPS port was specified, but no SSL config provided")
      }
      val cf = new SslContextFactory.Server()
      val configRoot = coreSpringProvider.getCoreContext.getEnvironment.getProperty(
        ReposeSpringProperties.stripSpringValueStupidity(ReposeSpringProperties.CORE.CONFIG_ROOT))
      cf.setKeyStorePath(FileUtilities.guardedAbsoluteFile(configRoot, ssl.getKeystoreFilename).getAbsolutePath)
      cf.setKeyStorePassword(ssl.getKeystorePassword)
      cf.setKeyManagerPassword(ssl.getKeyPassword)
      if (ssl.isNeedClientAuth) {
        cf.setNeedClientAuth(true)
        Option(ssl.getTruststoreFilename).foreach { truststoreFilename =>
          cf.setTrustStorePath(FileUtilities.guardedAbsoluteFile(configRoot, truststoreFilename).getAbsolutePath)
          cf.setTrustStorePassword(ssl.getTruststorePassword)
        }
      }

      val connector = new ServerConnector(s, cf, new LegacyMonitorHttpConnectionFactory())
      import scala.jdk.CollectionConverters._
      // Apply the configured includes and excludes in place of Jetty's defaults.
      cf.setIncludeProtocols()
      cf.setExcludeProtocols()
      cf.setIncludeCipherSuites()
      cf.setExcludeCipherSuites()
      Option(ssl.getIncludedProtocols).foreach(ip => cf.setIncludeProtocols(ip.getProtocol.asScala.toList*))
      Option(ssl.getExcludedProtocols).foreach(ep => cf.setExcludeProtocols(ep.getProtocol.asScala.toList*))
      Option(ssl.getIncludedCiphers).foreach(ic => cf.setIncludeCipherSuites(ic.getCipher.asScala.toList*))
      Option(ssl.getExcludedCiphers).foreach(ec => cf.setExcludeCipherSuites(ec.getCipher.asScala.toList*))
      cf.setRenegotiationAllowed(java.lang.Boolean.TRUE.equals(ssl.isTlsRenegotiationAllowed))
      configure(connector, port)
    }

    val connectors = List(httpConnector, httpsConnector).flatten
    if (connectors.isEmpty) {
      throw ServerInitializationException("At least one HTTP or HTTPS port must be specified")
    }
    s.setConnectors(connectors.toArray[Connector])

    val contextHandler = new ServletContextHandler()
    contextHandler.setContextPath("/")
    // Encoded slashes are accepted by the connectors and decoded consistently
    // by the servlet API, as in the supported rate-limiting URI contracts.
    contextHandler.getServletHandler.setDecodeAmbiguousURIs(true)
    contextHandler.addEventListener(httpChannelListener)
    contextHandler.addServlet(new ServletHolder(appContext.getBean("reposeRoutingServlet").asInstanceOf[HttpServlet]), "/*")

    val filterHolder = new FilterHolder()
    filterHolder.setFilter(appContext.getBean("reposeFilter").asInstanceOf[Filter])
    filterHolder.setDisplayName("ReposeFilter")

    val dispatchTypes = util.EnumSet.allOf(classOf[DispatcherType])
    contextHandler.addFilter(filterHolder, "/*", dispatchTypes)

    s.setHandler(contextHandler)

    // Preserve the Repose error response instead of Jetty's default HTML error page.
    s.setErrorHandler(new ErrorHandler() {
      override protected def generateResponse(request: Request, response: Response, code: Int,
                                              message: String, cause: Throwable, callback: Callback): Unit = {
        callback.succeeded()
      }
    })

    s.setRequestLog(requestLog)

    (httpConnector, httpsConnector, s)
  }
  private var isShutdown = false

  def runningHttpPort: Int = {
    httpConnector.map(_.getLocalPort).getOrElse(0)
  }

  def runningHttpsPort: Int = {
    httpsConnector.map(_.getLocalPort).getOrElse(0)
  }

  def start(): Unit = {
    if (isShutdown) {
      throw new Exception("Cannot start again a shutdown ReposeJettyServer")
    }
    server.start()
  }

  def restart(): ReposeJettyServer = {
    shutdown()
    new ReposeJettyServer(nodeContext, nodeId, httpPort, httpsPort, sslConfig, idleTimeout, httpChannelListener, requestLog, testMode)
  }

  def shutdown(): Unit = {
    isShutdown = true
    appContext.close()
    nodeContext.close()
    stop()
  }

  def stop(): Unit = {
    server.stop()
  }
}

object ReposeJettyServer {
  case class ServerInitializationException(message: String, cause: Throwable = null) extends Exception(message, cause)
}
