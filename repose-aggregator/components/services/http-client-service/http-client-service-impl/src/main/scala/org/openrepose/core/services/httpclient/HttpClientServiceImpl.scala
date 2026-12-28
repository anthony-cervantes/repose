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
package org.openrepose.core.services.httpclient

import com.typesafe.scalalogging.StrictLogging
import jakarta.annotation.{PostConstruct, PreDestroy}
import jakarta.inject.{Inject, Named}
import org.openrepose.commons.config.manager.UpdateListener
import org.openrepose.core.services.config.ConfigurationService
import org.openrepose.core.services.healthcheck.{HealthCheckService, HealthCheckServiceProxy, Severity}
import org.openrepose.core.services.httpclient.HttpClientServiceImpl._
import org.openrepose.core.services.httpclient.config.HttpConnectionPoolsConfig

import java.util.concurrent.atomic.AtomicReference
import scala.jdk.CollectionConverters._
import scala.util.control.NonFatal

@Named
class HttpClientServiceImpl @Inject()(configurationService: ConfigurationService,
                                      healthCheckService: HealthCheckService,
                                      httpClientProvider: HttpClientProvider,
                                      httpClientDecommissioner: HttpClientDecommissioner)
  extends HttpClientService with InternalHttpClientService with StrictLogging {

  private val pools = new AtomicReference[Option[Pools]](None)

  private var healthCheckServiceProxy: HealthCheckServiceProxy = _

  @PostConstruct
  def init(): Unit = {
    logger.debug("Initializing HttpClientService")

    healthCheckServiceProxy = healthCheckService.register()
    healthCheckServiceProxy.reportIssue(HealthCheckConfigurationIssue, HealthCheckConfigurationMessage, Severity.BROKEN)

    val defaultConfigSchemaUrl = getClass.getResource(DefaultConfigSchema)
    configurationService.subscribeTo(
      DefaultConfig,
      defaultConfigSchemaUrl,
      ConfigurationListener,
      classOf[HttpConnectionPoolsConfig])

    logger.debug("Initialized HttpClientService")
  }

  @PreDestroy
  def destroy(): Unit = {
    logger.debug("Destroying HttpClientService")

    configurationService.unsubscribeFrom(DefaultConfig, ConfigurationListener)
    replacePools(None)

    logger.debug("Destroyed HttpClientService")
  }

  override def getDefaultClient: HttpClientServiceClient = getClient(null)

  override def getClient(clientId: String): HttpClientServiceClient =
    new HttpClientServiceClient(this, httpClientDecommissioner, clientId)

  override def getInternalClient(clientId: String): InternalHttpClient = {
    val current = pools.get().getOrElse(throw new IllegalStateException(s"$ServiceName has not yet been initialized"))
    if (clientId == null) current.default
    else current.byId.getOrElse(clientId, {
      logger.warn("Client {} not available -- returning the default client", clientId)
      current.default
    })
  }

  private def replacePools(next: Option[Pools]): Unit =
    pools.getAndSet(next).foreach(_.byId.values.foreach(httpClientDecommissioner.decommissionClient))

  private object ConfigurationListener extends UpdateListener[HttpConnectionPoolsConfig] {
    override def configurationUpdated(configurationObject: HttpConnectionPoolsConfig): Unit = {
      val configs = configurationObject.getPool.asScala
      val defaultId = configs.find(_.isDefault).getOrElse(throw new IllegalArgumentException("Missing default HTTP pool")).getId
      var clients = Map.empty[String, InternalHttpClient]
      try {
        configs.foreach { config =>
          clients += config.getId -> httpClientProvider.createClient(config)
        }
      } catch {
        case NonFatal(error) =>
          clients.values.foreach(httpClientDecommissioner.decommissionClient)
          throw error
      }

      // Publish the default and the named clients together, only after all pools are ready.
      replacePools(Some(Pools(clients(defaultId), clients)))
      healthCheckServiceProxy.resolveIssue(HealthCheckConfigurationIssue)
    }

    override def isInitialized: Boolean = pools.get().isDefined
  }
}

object HttpClientServiceImpl {
  private final case class Pools(default: InternalHttpClient, byId: Map[String, InternalHttpClient])

  final val ServiceName: String = "http-client-service"
  final val DefaultConfig: String = "http-connection-pool.cfg.xml"
  final val DefaultConfigSchema: String = "/META-INF/schema/config/http-connection-pool.xsd"
  final val HealthCheckConfigurationIssue: String = "HttpClientServiceReport"
  final val HealthCheckConfigurationMessage: String = "Http Client Service Configuration Error"
}
