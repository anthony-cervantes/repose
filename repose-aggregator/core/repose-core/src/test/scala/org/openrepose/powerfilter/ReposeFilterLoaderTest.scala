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

import java.net.URL
import org.scalatest.funspec.{AnyFunSpec => FunSpec}
import org.scalatest.matchers.should.Matchers

import jakarta.servlet.{Filter, ServletContext}
import org.apache.logging.log4j.LogManager
import org.apache.logging.log4j.core.LoggerContext
import org.apache.logging.log4j.core.test.appender.ListAppender
import org.junit.Assert.assertTrue
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.{any, isA, eq => isEq}
import org.mockito.Mockito.{doThrow, never, times, verify, when}
import org.openrepose.commons.config.manager.UpdateListener
import org.openrepose.commons.utils.classloader.EarClassLoaderContext
import org.openrepose.core.Marshaller.systemModelString
import org.openrepose.core.services.classloader.ClassLoaderManagerService
import org.openrepose.core.services.config.ConfigurationService
import org.openrepose.core.services.deploy.ApplicationDeploymentEvent.APPLICATION_COLLECTION_MODIFIED
import org.openrepose.core.services.deploy.ApplicationDeploymentEvent
import org.openrepose.core.services.event.EventService
import org.openrepose.core.services.event.impl.SimpleEvent
import org.openrepose.core.services.healthcheck.{HealthCheckService, HealthCheckServiceProxy, Severity}
import org.openrepose.core.services.jmx.ConfigurationInformation
import org.openrepose.core.systemmodel.config.{SystemModel, TracingHeaderConfig, Filter => FilterConfig}
import org.openrepose.powerfilter.ReposeFilterLoader.{ApplicationDeploymentHealthReport, FilterContext, FilterContextList, FilterContextRegistrar}
import org.openrepose.powerfilter.ReposeFilterLoaderTest._
import org.scalatestplus.junit.JUnitRunner
import org.scalatestplus.mockito.MockitoSugar
import org.scalatest.{BeforeAndAfterEach, OptionValues}
import org.springframework.context.ApplicationContext
import org.springframework.context.support.AbstractApplicationContext

import scala.jdk.CollectionConverters._

@RunWith(classOf[JUnitRunner])
class ReposeFilterLoaderTest extends FunSpec with Matchers with MockitoSugar with BeforeAndAfterEach with OptionValues {
  var configurationService: ConfigurationService = _
  var eventService: EventService = _
  var healthCheckService: HealthCheckService = _
  var healthCheckServiceProxy: HealthCheckServiceProxy = _
  var artifactManager: ClassLoaderManagerService = _
  var applicationContext: ApplicationContext = _
  var configurationInformation: ConfigurationInformation = _
  var reposeFilterLoader: ReposeFilterLoader = _
  var loggerContext: LoggerContext = _
  var listAppender: ListAppender = _

  override def beforeEach(): Unit = {
    configurationService = mock[ConfigurationService]
    eventService = mock[EventService]
    healthCheckService = mock[HealthCheckService]
    healthCheckServiceProxy = mock[HealthCheckServiceProxy]
    when(healthCheckService.register).thenReturn(healthCheckServiceProxy)
    artifactManager = mock[ClassLoaderManagerService]
    applicationContext = mock[ApplicationContext]
    configurationInformation = mock[ConfigurationInformation]

    reposeFilterLoader = new ReposeFilterLoader(
      NodeId,
      configurationService,
      eventService,
      healthCheckService,
      artifactManager,
      applicationContext,
      configurationInformation)

    loggerContext = LogManager.getContext(false).asInstanceOf[LoggerContext]
    listAppender = loggerContext.getConfiguration.getAppender("List0").asInstanceOf[ListAppender]
    listAppender.clear()
  }

  describe("init") {
    it("should subscribe an configuration listener") {
      reposeFilterLoader.init()

      verify(configurationService).subscribeTo(
        isEq("system-model.cfg.xml"),
        any[URL](),
        isA(classOf[UpdateListener[SystemModel]]),
        isA(classOf[Class[SystemModel]]))
      verify(healthCheckService).register()
      verify(eventService).listen(isEq(reposeFilterLoader), any[ApplicationDeploymentEvent])
    }
  }

  describe("destroy") {
    it("should unsubscribe a configuration listener") {
      reposeFilterLoader.destroy()

      verify(configurationService).unsubscribeFrom(
        isEq("system-model.cfg.xml"),
        isA(classOf[UpdateListener[SystemModel]]))
      verify(healthCheckServiceProxy).deregister()
      verify(eventService).squelch(isEq(reposeFilterLoader), any[ApplicationDeploymentEvent])
    }
  }

  describe("isInitialized") {
    it("should return false if a configuration has not yet been read") {
      reposeFilterLoader.isInitialized shouldBe false
    }

    it("should return true if a configuration has been read") {
      reposeFilterLoader.configurationUpdated(systemModelString(SystemModelXml))

      reposeFilterLoader.isInitialized shouldBe true
    }

    it("should not update internal configuration without other inputs") {
      reposeFilterLoader.configurationUpdated(systemModelString(SystemModelXml))

      val messageList = listAppender.getEvents.asScala.map(_.getMessage.getFormattedMessage)
      messageList.filter(_.contains("Not ready to update yet.")) should have length 1
    }
  }

  describe("onEvent") {
    it("should report duplicate applications until they are removed") {
      def update(names: String*): Unit =
        reposeFilterLoader.onEvent(new SimpleEvent(APPLICATION_COLLECTION_MODIFIED, names.asJava, eventService))

      update("one", "two", "two")
      verify(healthCheckServiceProxy).reportIssue(isEq(ApplicationDeploymentHealthReport), any[String], isEq(Severity.BROKEN))
      verify(healthCheckServiceProxy, never).resolveIssue(ApplicationDeploymentHealthReport)
      update("two")
      verify(healthCheckServiceProxy).resolveIssue(ApplicationDeploymentHealthReport)
    }


    it("should deploy once per snapshot even when the startup notification arrives late") {
      val initial = systemModelString(SystemModelXml)
      initial.setFilters(null)
      val deployment = List(mock[EarClassLoaderContext]).asJava
      when(artifactManager.getLoadedApplications).thenReturn(deployment)
      when(artifactManager.allArtifactsLoaded()).thenReturn(true)
      reposeFilterLoader.configurationUpdated(initial)
      reposeFilterLoader.setServletContext(mock[ServletContext])

      def notifyDeployment(): Unit =
        reposeFilterLoader.onEvent(new SimpleEvent(APPLICATION_COLLECTION_MODIFIED, List("app").asJava, eventService))

      notifyDeployment()
      verify(configurationInformation).updateNodeStatus(NodeId, true)

      when(artifactManager.getLoadedApplications).thenReturn(List(mock[EarClassLoaderContext]).asJava)
      when(artifactManager.allArtifactsLoaded()).thenReturn(false)
      notifyDeployment()
      verify(configurationInformation).updateNodeStatus(NodeId, true)

      when(artifactManager.allArtifactsLoaded()).thenReturn(true)
      notifyDeployment()
      notifyDeployment()
      verify(configurationInformation, times(2)).updateNodeStatus(NodeId, true)

      val replacement = systemModelString(SystemModelXml)
      replacement.setFilters(null)
      replacement.setRewriteHostHeader(false)
      reposeFilterLoader.configurationUpdated(replacement)
      verify(configurationInformation, times(3)).updateNodeStatus(NodeId, true)
      reposeFilterLoader.setServletContext(mock[ServletContext])
      verify(configurationInformation, times(4)).updateNodeStatus(NodeId, true)
    }

    it("should retry a failed deployment when the same snapshot is reported again") {
      when(artifactManager.getLoadedApplications).thenReturn(List.empty[EarClassLoaderContext].asJava)
      when(artifactManager.allArtifactsLoaded()).thenReturn(true)
      reposeFilterLoader.setServletContext(mock[ServletContext])
      reposeFilterLoader.configurationUpdated(systemModelString(SystemModelXml))
      reposeFilterLoader.onEvent(new SimpleEvent(APPLICATION_COLLECTION_MODIFIED, List("app").asJava, eventService))

      verify(configurationInformation, times(2)).updateNodeStatus(NodeId, false)
      reposeFilterLoader.getFilterContextList shouldBe empty
    }
  }

  describe("setServletContext") {
    it("should not update internal configuration without other inputs") {
      reposeFilterLoader.setServletContext(mock[ServletContext])

      val messageList = listAppender.getEvents.asScala.map(_.getMessage.getFormattedMessage)
      messageList.filter(_.contains("Not ready to update yet.")) should have length 1
    }
  }

  describe("getFilterContextList") {
    it("should return an empty list if the internals have not been configured") {
      assertTrue("The FilterContextList should be empty.", reposeFilterLoader.getFilterContextList.isEmpty)
    }

    it("should make a configured chain available until the loader shuts down") {
      when(artifactManager.allArtifactsLoaded()).thenReturn(true)
      val systemModel = systemModelString(SystemModelXml)
      systemModel.setFilters(null)
      reposeFilterLoader.setServletContext(mock[ServletContext])
      reposeFilterLoader.configurationUpdated(systemModel)

      val chain = reposeFilterLoader.getFilterContextList.value
      chain.filterContexts shouldBe empty
      reposeFilterLoader.destroy()
      reposeFilterLoader.getFilterContextList shouldBe empty
      chain.close()
    }
  }

  describe("getTracingHeaderConfig") {
    it("should return None if a configuration has not yet been read") {
      reposeFilterLoader.getTracingHeaderConfig shouldBe None
    }

    it("should return None if a configuration has been read ") {
      reposeFilterLoader.configurationUpdated(systemModelString(SystemModelXml))

      reposeFilterLoader.getTracingHeaderConfig shouldBe None
    }

    it("should return Some value if a configuration has been read") {
      val systemModel = systemModelString(SystemModelXml)
      systemModel.setTracingHeader(new TracingHeaderConfig())
      reposeFilterLoader.configurationUpdated(systemModel)

      reposeFilterLoader.getTracingHeaderConfig.value should not be null
    }
  }

  describe("Filter chain lifetime") {
    def context(name: String): FilterContext = {
      val config = new FilterConfig
      config.setName(name)
      FilterContext(mock[Filter], config, _ => true, mock[AbstractApplicationContext])
    }

    it("should release a request through its registrar") {
      val registrar = mock[FilterContextRegistrar]
      val request = FilterContextList(registrar, List(context("foo")), None)
      request.close()
      verify(registrar).release(request)
    }

    it("should keep the filters available between requests and close an unused chain once") {
      val first = context("foo")
      val registrar = new FilterContextRegistrar(List(first), None)
      val request = registrar.bind()
      request.filterContexts.map(_.filterConfig.getName) shouldBe List("foo")
      request.close()
      verify(first.filter, never).destroy()

      registrar.close()
      registrar.close()
      intercept[IllegalStateException](registrar.bind())
      verify(first.filter).destroy()
      verify(first.appContext).close()
    }

    it("should wait for every request even if one is released twice") {
      val first = context("foo")
      val registrar = new FilterContextRegistrar(List(first), None)
      val one = registrar.bind()
      val two = registrar.bind()
      registrar.close()
      one.close()
      one.close()
      verify(first.filter, never).destroy()
      two.close()
      two.close()
      registrar.close()
      verify(first.filter).destroy()
      verify(first.appContext).close()
    }

    it("should close every initialized filter if a subsequent filter fails to load") {
      val first = context("first")
      val second = context("second")
      val error = new FilterInitializationException("missing filter")
      doThrow(new IllegalStateException("destroy failed")).when(first.filter).destroy()

      val failure = intercept[FilterInitializationException] {
        ReposeFilterLoader.initializeFilters(List(first.filterConfig, second.filterConfig, new FilterConfig)) {
          case config if config eq first.filterConfig => first
          case config if config eq second.filterConfig => second
          case _ => throw error
        }
      }

      failure shouldBe error
      List(first, second).foreach { loaded =>
        verify(loaded.filter).destroy()
        verify(loaded.appContext).close()
      }
    }
  }
}

object ReposeFilterLoaderTest {
  final val NodeId = "NodeId"
  final val FilterName = "some-filter"
  final val SystemModelXml =
    s"""<?xml version="1.0" encoding="UTF-8"?>
       |<system-model xmlns="http://docs.openrepose.org/repose/system-model/v2.0">
       |    <nodes>
       |        <node id="$NodeId" hostname="localhost" http-port="8080"/>
       |    </nodes>
       |    <filters>
       |        <filter name="$FilterName"/>
       |    </filters>
       |    <destinations>
       |        <endpoint id="target" protocol="http" port="8081" default="true"/>
       |    </destinations>
       |</system-model>
       |""".stripMargin
}
