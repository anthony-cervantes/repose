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
package org.openrepose.powerfilter

import java.util
import java.util.UUID

import com.oracle.javaee6.FilterType
import com.typesafe.scalalogging.StrictLogging
import jakarta.annotation.{PostConstruct, PreDestroy}
import jakarta.inject.{Inject, Named}
import jakarta.servlet.{Filter, ServletContext}
import org.openrepose.commons.config.manager.UpdateListener
import org.openrepose.commons.utils.classloader.EarClassLoaderContext
import org.openrepose.commons.utils.servlet.http.HttpServletRequestWrapper
import org.openrepose.core.services.classloader.ClassLoaderManagerService
import org.openrepose.core.services.config.ConfigurationService
import org.openrepose.core.services.deploy.ApplicationDeploymentEvent.APPLICATION_COLLECTION_MODIFIED
import org.openrepose.core.services.deploy.ApplicationDeploymentEvent
import org.openrepose.core.services.event.PowerFilterEvent.POWER_FILTER_CONFIGURED
import org.openrepose.core.services.event.{Event, EventListener, EventService}
import org.openrepose.core.services.healthcheck.{HealthCheckService, Severity}
import org.openrepose.core.services.jmx.ConfigurationInformation
import org.openrepose.core.spring.{CoreSpringProvider, ReposeSpringProperties}
import org.openrepose.core.systemmodel.config.{Filter => FilterConfig, _}
import org.openrepose.powerfilter.ReposeFilterLoader._
import org.openrepose.powerfilter.filtercontext.FilterConfigWrapper
import org.springframework.beans.factory.NoSuchBeanDefinitionException
import org.springframework.beans.factory.annotation.Value
import org.springframework.context.ApplicationContext
import org.springframework.context.support.AbstractApplicationContext

import scala.jdk.CollectionConverters._
import scala.util.control.NonFatal

@Named("reposeFilterLoader")
class ReposeFilterLoader @Inject()(@Value(ReposeSpringProperties.NODE.NODE_ID) nodeId: String,
                                   configurationService: ConfigurationService,
                                   eventService: EventService,
                                   healthCheckService: HealthCheckService,
                                   artifactManager: ClassLoaderManagerService,
                                   applicationContext: ApplicationContext,
                                   configurationInformation: ConfigurationInformation)
  extends UpdateListener[SystemModel]
    with EventListener[ApplicationDeploymentEvent, util.List[String]]
    with StrictLogging {

  private val healthCheckServiceProxy = healthCheckService.register
  @volatile private var currentSystemModel: Option[SystemModel] = None
  private var currentFilterContextRegistrar: Option[FilterContextRegistrar] = None
  @volatile private var currentServletContext: Option[ServletContext] = None
  private val configurationLock = new Object
  private var activeConfiguration: Option[ChainConfiguration] = None
  private val registrarLock = new Object
  @volatile private var initialized: Boolean = false

  @PostConstruct
  def init(): Unit = {
    logger.info("{} -- Initializing ReposeFilterLoader", nodeId)
    val xsdURL = getClass.getResource("/META-INF/schema/system-model/system-model.xsd")
    configurationService.subscribeTo("system-model.cfg.xml", xsdURL, this, classOf[SystemModel])
    eventService.listen(this, APPLICATION_COLLECTION_MODIFIED)
    logger.trace("{} -- initialized.", nodeId)
  }

  @PreDestroy
  def destroy(): Unit = {
    logger.trace("{} -- destroying ...", nodeId)
    eventService.squelch(this, APPLICATION_COLLECTION_MODIFIED)
    configurationService.unsubscribeFrom("system-model.cfg.xml", this)
    configurationLock.synchronized {
      currentServletContext = None
      activeConfiguration = None
      replaceRegistrar(None)
    }
    healthCheckServiceProxy.deregister()
    logger.info("{} -- Destroyed ReposeFilterLoader", nodeId)
  }

  override def configurationUpdated(configurationObject: SystemModel): Unit = {
    logger.debug("{} New system model configuration provided", nodeId)
    currentSystemModel = Option(configurationObject)
    currentSystemModel.foreach { _ =>
      logger.debug("{} -- issuing POWER_FILTER_CONFIGURED event from a configuration update", nodeId)
      eventService.newEvent(POWER_FILTER_CONFIGURED, System.currentTimeMillis)
    }
    configurationCheck()
    initialized = true
  }

  override def isInitialized: Boolean = initialized

  override def onEvent(e: Event[ApplicationDeploymentEvent, util.List[String]]): Unit = {
    logger.info("{} -- Application collection has been modified. Application that changed: {}", nodeId, e.payload)
    val duplicates = e.payload().asScala.groupBy(identity).collect { case (name, versions) if versions.size > 1 => name }
    if (duplicates.isEmpty) {
      healthCheckServiceProxy.resolveIssue(ApplicationDeploymentHealthReport)
    } else {
      val message = s"Please review your artifacts directory, multiple versions of the artifact${if (duplicates.size > 1) "s" else ""} exist! (${duplicates.mkString(",")})"
      healthCheckServiceProxy.reportIssue(ApplicationDeploymentHealthReport, message, Severity.BROKEN)
      logger.error(message)
    }
    configurationCheck()
  }

  def setServletContext(newServletContext: ServletContext): Unit = {
    currentServletContext = Option(newServletContext)
    configurationCheck()
  }

  def getFilterContextList: Option[FilterContextList] = registrarLock.synchronized {
    currentFilterContextRegistrar.map(_.bind())
  }

  // Acquire and swap under the same lock. Building or closing a chain must not block new requests.
  private def replaceRegistrar(next: Option[FilterContextRegistrar]): Unit = {
    val previous = registrarLock.synchronized {
      val old = currentFilterContextRegistrar
      currentFilterContextRegistrar = next
      old
    }
    previous.foreach(_.close())
  }

  def getTracingHeaderConfig: Option[TracingHeaderConfig] = currentSystemModel.map(_.getTracingHeader).flatMap(Option.apply)

  /**
    * Triggered each time the event service triggers an app deploy and when the system model is updated.
    */
  private def configurationCheck(): Unit = configurationLock.synchronized {
    (currentSystemModel, currentServletContext) match {
      case (Some(model), Some(context)) if artifactManager.allArtifactsLoaded =>
        // The servlet can start with a deployment whose notification is still queued.
        val next = ChainConfiguration(model, context, artifactManager.getLoadedApplications)
        if (!activeConfiguration.contains(next)) updateConfiguration(next)
      case _ =>
        logger.trace("{} -- Not ready to update yet.", nodeId)
    }
  }

  private def updateConfiguration(next: ChainConfiguration): Unit = {
    try {
      val filters = Option(next.model.getFilters)
      val newFilterChain = initializeFilters(filters.toList.flatMap(_.getFilter.asScala)) { filter =>
        loadFilterContext(next.applications, filter, next.servletContext)
      }
      val bypass = filters.flatMap(list => Option(list.getBypassUriRegex))
      replaceRegistrar(Some(new FilterContextRegistrar(newFilterChain, bypass)))
      activeConfiguration = Some(next)

      val filterChainInfo = newFilterChain.map(ctx => ctx.filter.getClass.getName).mkString(",")
      logger.debug("{} -- Repose filter chain: {}", nodeId, filterChainInfo)

      logger.info("{} -- Repose ready", nodeId)
      configurationInformation.updateNodeStatus(nodeId, true)
    } catch {
      case fie: FilterInitializationException =>
        activeConfiguration = None
        logger.error("{} -- Unable to create new filter chain.", nodeId, fie)
        configurationInformation.updateNodeStatus(nodeId, false)
    }
  }

  @throws[FilterInitializationException]
  private def loadFilterContext(loadedApplications: util.Collection[EarClassLoaderContext], filterConfig: FilterConfig, servletContext: ServletContext): FilterContext = {
    loadedApplications.asScala.iterator.map { classLoaderContext =>
      (classLoaderContext.getEarDescriptor.getRegisteredFilters.get(filterConfig.getName), classLoaderContext.getClassLoader)
    }.find { case (filterType, _) => filterType != null } match {
      case Some((filterType, filterClassLoader)) =>
        getFilterContext(filterConfig, servletContext, filterType, filterClassLoader)
      case None =>
        val message = s"Unable to satisfy requested filter chain - none of the loaded artifacts supply a filter named ${filterConfig.getName}"
        logger.error(message)
        throw new FilterInitializationException(message)
    }
  }

  @throws[FilterInitializationException]
  private def getFilterContext(filterConfig: FilterConfig, servletContext: ServletContext, filterType: FilterType, filterClassLoader: ClassLoader): FilterContext = {
    val filterClassName = filterType.getFilterClass.getValue
    val filterContext = try {
      CoreSpringProvider.getContextForFilter(applicationContext, filterClassLoader, filterClassName, getUniqueContextName(filterConfig))
    } catch {
      case e: ClassNotFoundException =>
        throw new FilterInitializationException(s"Requested filter, $filterClassName does not exist in any loaded artifacts", e)
      case NonFatal(e) =>
        throw new FilterInitializationException(s"Failed to create the application context for $filterClassName", e)
    }
    try {
      val filterClass: Class[_] = filterClassLoader.loadClass(filterClassName)
      val newFilterInstance: Filter = try {
        filterContext.getBean(filterClass).asInstanceOf[Filter]
      } catch {
        case e: NoSuchBeanDefinitionException =>
          logger.debug("Could not load the filter {} using Spring. Will try to manually load the class instead.", filterClassName, e)
          val rtnFilterInstance = filterClass.getDeclaredConstructor().newInstance().asInstanceOf[Filter]
          filterContext.getBeanFactory.registerSingleton(rtnFilterInstance.getClass.getName, rtnFilterInstance)
          rtnFilterInstance
      }
      val context = FilterContext(newFilterInstance, filterConfig, filterConfig.getFilterCriterion.evaluate, filterContext)
      newFilterInstance.init(new FilterConfigWrapper(servletContext, filterType, filterConfig.getConfiguration))
      logger.info("Filter Instance: {} successfully created", newFilterInstance)
      context
    } catch {
      case NonFatal(e) =>
        try filterContext.close()
        catch { case NonFatal(closeError) => e.addSuppressed(closeError) }
        val message = e match {
          case _: ClassCastException => s"Requested filter, $filterClassName is not of type jakarta.servlet.Filter"
          case _: ReflectiveOperationException => s"Requested filter, $filterClassName is not an annotated Component nor does it have a public zero-argument constructor."
          case _ => s"Failed to initialize filter $filterClassName"
        }
        throw new FilterInitializationException(message, e)
    }
  }

  private def getUniqueContextName(filterInfo: FilterConfig): String = {
    val sb = new StringBuilder
    if (filterInfo.getId != null) sb.append(filterInfo.getId).append("-")
    sb.append(filterInfo.getName).append("-")
    sb.append(UUID.randomUUID.toString)
    sb.toString
  }
}

object ReposeFilterLoader {
  private case class ChainConfiguration(model: SystemModel, servletContext: ServletContext, applications: util.Collection[EarClassLoaderContext])

  case class FilterContext(filter: Filter, filterConfig: FilterConfig, shouldRun: HttpServletRequestWrapper => Boolean, appContext: AbstractApplicationContext)

  case class FilterContextList(registrar: FilterContextRegistrar, filterContexts: List[FilterContext], bypassUriRegex: Option[String]) extends AutoCloseable {
    override def close(): Unit = registrar.release(this)
  }

  private[powerfilter] def initializeFilters(filters: List[FilterConfig])(load: FilterConfig => FilterContext): List[FilterContext] = {
    val ready = List.newBuilder[FilterContext]
    try {
      filters.foreach(filter => ready += load(filter))
      ready.result()
    } catch {
      case NonFatal(error) =>
        destroyFilters(ready.result())
        throw error
    }
  }

  private def destroyFilters(filters: List[FilterContext]): Unit = filters.foreach { context =>
    try {
      try context.filter.destroy()
      finally Option(context.appContext).foreach(_.close())
    } catch {
      case NonFatal(error) =>
        org.slf4j.LoggerFactory.getLogger(classOf[ReposeFilterLoader]).error("Failed to destroy a filter context", error)
    }
  }

  class FilterContextRegistrar(val filterContexts: List[FilterContext], val bypassUriRegex: Option[String]) extends AutoCloseable {
    // FilterContextList is a case class. Two different requests can have equal lists.
    private val inUse = util.Collections.newSetFromMap(new util.IdentityHashMap[FilterContextList, java.lang.Boolean]())
    private var closed = false

    def bind(): FilterContextList = synchronized {
      if (closed) throw new IllegalStateException("Cannot bind a retired filter chain")
      val request = FilterContextList(this, filterContexts, bypassUriRegex)
      inUse.add(request)
      request
    }

    def release(request: FilterContextList): Unit = {
      if (synchronized { inUse.remove(request) && closed && inUse.isEmpty }) destroyFilters(filterContexts)
    }

    override def close(): Unit = {
      val unused = synchronized {
        val destroy = !closed && inUse.isEmpty
        closed = true
        destroy
      }
      if (unused) destroyFilters(filterContexts)
    }
  }

  val ApplicationDeploymentHealthReport = "ApplicationDeploymentError"
}
