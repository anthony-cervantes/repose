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
import jakarta.servlet.{Filter, ServletContext, ServletException}
import org.openrepose.commons.config.manager.UpdateListener
import org.openrepose.commons.utils.classloader.EarClassLoaderContext
import org.openrepose.commons.utils.servlet.http.HttpServletRequestWrapper
import org.openrepose.core.services.classloader.ClassLoaderManagerService
import org.openrepose.core.services.config.ConfigurationService
import org.openrepose.core.services.deploy.ApplicationDeploymentEvent.APPLICATION_COLLECTION_MODIFIED
import org.openrepose.core.services.deploy.{ApplicationDeploymentEvent, ArtifactManager}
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

@Named("reposeFilterLoader")
class ReposeFilterLoader @Inject()(@Value(ReposeSpringProperties.NODE.NODE_ID) nodeId: String,
                                   configurationService: ConfigurationService,
                                   eventService: EventService,
                                   healthCheckService: HealthCheckService,
                                   artifactManager: ArtifactManager,
                                   applicationContext: ApplicationContext,
                                   configurationInformation: ConfigurationInformation,
                                   classLoaderManagerService: ClassLoaderManagerService)
  extends UpdateListener[SystemModel]
    with EventListener[ApplicationDeploymentEvent, util.List[String]]
    with StrictLogging {

  private val healthCheckServiceProxy = healthCheckService.register
  @volatile private var currentSystemModel: Option[SystemModel] = None
  private var currentFilterContextRegistrar: Option[FilterContextRegistrar] = None
  @volatile private var currentServletContext: Option[ServletContext] = None
  private val configurationLock = new Object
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
    if (artifactManager.allArtifactsLoaded) {
      configurationCheck()
    }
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
    (currentSystemModel, currentServletContext, artifactManager.allArtifactsLoaded) match {
      case (Some(systemModel), Some(servletContext), true) =>
        updateConfiguration(systemModel, servletContext)
      case _ =>
        logger.trace("{} -- Not ready to update yet.", nodeId)
    }
  }

  private def updateConfiguration(systemModel: SystemModel, servletContext: ServletContext): Unit = {
    try {
      val newFilterChain = Option(systemModel.getFilters) match {
        case Some(listOfFilters: FilterList) => buildFilterContexts(servletContext, listOfFilters.getFilter.asScala.toList)
        case _ => List.empty[FilterContext]
      }

      val bypass = Option(systemModel.getFilters).flatMap(filters => Option(filters.getBypassUriRegex))
      replaceRegistrar(Some(new FilterContextRegistrar(newFilterChain, bypass)))

      val filterChainInfo = newFilterChain.map(ctx => ctx.filter.getClass.getName).mkString(",")
      logger.debug("{} -- Repose filter chain: {}", nodeId, filterChainInfo)

      logger.info("{} -- Repose ready", nodeId)
      configurationInformation.updateNodeStatus(nodeId, true)
    } catch {
      case fie: FilterInitializationException =>
        logger.error("{} -- Unable to create new filter chain.", nodeId, fie)
        configurationInformation.updateNodeStatus(nodeId, false)
    }
  }

  @throws[FilterInitializationException]
  private def buildFilterContexts(servletContext: ServletContext, filtersToCreate: List[FilterConfig]): List[FilterContext] = {
    filtersToCreate.map { filterToCreate =>
      if (classLoaderManagerService.hasFilter(filterToCreate.getName)) {
        loadFilterContext(classLoaderManagerService.getLoadedApplications, filterToCreate, servletContext)
      } else {
        val message = s"Unable to satisfy requested filter chain - none of the loaded artifacts supply a filter named ${filterToCreate.getName}"
        logger.error(message)
        throw new FilterInitializationException(message)
      }
    }
  }

  /**
    * Load a FilterContext for a filter
    *
    * @param loadedApplications The list of EarClassLoaders
    * @param filterConfig       The Jaxb filter configuration information from the system-model
    * @param servletContext     The Servlet Context to build the new Filter Config Wrapper with
    * @return a FilterContext containing an instance of the filter and metatadata
    * @throws org.openrepose.powerfilter.FilterInitializationException
    */
  @throws[FilterInitializationException]
  private def loadFilterContext(loadedApplications: util.Collection[EarClassLoaderContext], filterConfig: FilterConfig, servletContext: ServletContext): FilterContext = {
    loadedApplications.asScala.iterator.map { classLoaderContext =>
      (classLoaderContext.getEarDescriptor.getRegisteredFilters.get(filterConfig.getName), classLoaderContext.getClassLoader)
    }.find { case (filterType, _) => filterType != null } match {
      case Some((filterType, filterClassLoader)) =>
        // We got a Filter Type and a classloader, so do actual work
        getFilterContext(filterConfig, servletContext, filterType, filterClassLoader)
      case None =>
        throw new FilterInitializationException(s"Requested filter, ${filterConfig.getName} can not be found.")
    }
  }

  @throws[FilterInitializationException]
  private def getFilterContext(filterConfig: FilterConfig, servletContext: ServletContext, filterType: FilterType, filterClassLoader: ClassLoader): FilterContext = {
    val filterClassName = filterType.getFilterClass.getValue
    try {
      logger.info("Getting child application context for {} using classloader {}", filterClassName, filterClassLoader.toString)
      val filterContext = CoreSpringProvider.getContextForFilter(applicationContext, filterClassLoader, filterClassName, getUniqueContextName(filterConfig))
      //Get the specific class to load from the application context
      val filterClass: Class[_] = filterClassLoader.loadClass(filterClassName)
      val newFilterInstance: Filter = try {
        filterContext.getBean(filterClass).asInstanceOf[Filter]
      } catch {
        case e: NoSuchBeanDefinitionException =>
          logger.debug("Could not load the filter {} using Spring. Will try to manually load the class instead.", filterClassName, e)
          //Spring didn't load the filter as a bean, try manually creating a new instance of the class
          val rtnFilterInstance = filterClass.getDeclaredConstructor().newInstance().asInstanceOf[Filter]
          //Add the instance to the application context using its full class name
          filterContext.getBeanFactory.registerSingleton(rtnFilterInstance.getClass.getName, rtnFilterInstance)
          rtnFilterInstance
      }
      newFilterInstance.init(new FilterConfigWrapper(servletContext, filterType, filterConfig.getConfiguration))
      logger.info("Filter Instance: {} successfully created", newFilterInstance)
      FilterContext(newFilterInstance, filterConfig, filterConfig.getFilterCriterion.evaluate, filterContext)
    } catch {
      case e: ClassNotFoundException =>
        throw new FilterInitializationException(s"Requested filter, $filterClassName does not exist in any loaded artifacts", e)
      case e: ServletException =>
        val message = s"Failed to initialize filter $filterClassName"
        logger.error(message)
        throw new FilterInitializationException(message, e)
      case e: ClassCastException =>
        throw new FilterInitializationException(s"Requested filter, $filterClassName is not of type jakarta.servlet.Filter", e)
      case e: ReflectiveOperationException =>
        throw new FilterInitializationException(s"Requested filter, $filterClassName is not an annotated Component nor does it have a public zero-argument constructor.", e)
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

  case class FilterContext(filter: Filter, filterConfig: FilterConfig, shouldRun: HttpServletRequestWrapper => Boolean, appContext: AbstractApplicationContext)

  case class FilterContextList(registrar: FilterContextRegistrar, filterContexts: List[FilterContext], bypassUriRegex: Option[String]) extends AutoCloseable {
    override def close(): Unit = registrar.release(this)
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
      if (synchronized { inUse.remove(request) && closed && inUse.isEmpty }) destroyFilters()
    }

    override def close(): Unit = {
      val unused = synchronized {
        val destroy = !closed && inUse.isEmpty
        closed = true
        destroy
      }
      if (unused) destroyFilters()
    }

    private def destroyFilters(): Unit = {
      filterContexts.foreach { context =>
        try Option(context.filter).foreach(_.destroy())
        finally Option(context.appContext).foreach(_.close())
      }
    }
  }

  val ApplicationDeploymentHealthReport = "ApplicationDeploymentError"
}
