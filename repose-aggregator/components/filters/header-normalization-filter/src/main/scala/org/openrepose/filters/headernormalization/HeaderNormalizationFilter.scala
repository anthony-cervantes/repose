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
package org.openrepose.filters.headernormalization

import java.util.{Locale, Optional}

import com.codahale.metrics.MetricRegistry
import com.typesafe.scalalogging.StrictLogging
import jakarta.inject.{Inject, Named}
import jakarta.servlet._
import jakarta.servlet.http.{HttpServletRequest, HttpServletResponse}
import org.openrepose.commons.utils.servlet.http.ResponseMode.{MUTABLE, PASSTHROUGH}
import org.openrepose.commons.utils.servlet.http.{HttpServletRequestWrapper, HttpServletResponseWrapper}
import org.openrepose.commons.utils.string.RegexString
import org.openrepose.core.filter.AbstractConfiguredFilter
import org.openrepose.core.services.config.ConfigurationService
import org.openrepose.core.services.reporting.metrics.{MetricNameUtility, MetricsService}
import org.openrepose.filters.headernormalization.HeaderNormalizationFilter._
import org.openrepose.filters.headernormalization.config.{HeaderNormalizationConfig, HttpHeaderList, HttpMethod, RequestResponse, Target => ConfigTarget}

import scala.jdk.CollectionConverters._

@Named
class HeaderNormalizationFilter @Inject()(configurationService: ConfigurationService, optMetricsService: Optional[MetricsService])
  extends AbstractConfiguredFilter[HeaderNormalizationConfig](configurationService) with StrictLogging {

  override val DEFAULT_CONFIG: String = "header-normalization.cfg.xml"
  override val SCHEMA_LOCATION: String = "/META-INF/schema/config/header-normalization-configuration.xsd"

  @volatile private var rules: Rules = _
  private val metricsService = Option(optMetricsService.orElse(null))

  override def doWork(servletRequest: HttpServletRequest, servletResponse: HttpServletResponse, filterChain: FilterChain): Unit = {
    // A reload during the filter chain must not mix request and response rules.
    val current = rules
    val request = new HttpServletRequestWrapper(servletRequest)

    def normalize(targets: Seq[Target], prefix: String, names: => Set[String], remove: String => Unit): Unit = {
      targets.foreach { target =>
        if (target.matches(request)) {
          val toRemove = target.access match {
            case WhiteList => names.filterNot(name => target.headers.contains(name.toLowerCase(Locale.ROOT)))
            case BlackList => target.headers
          }
          toRemove.foreach(remove)
          metricsService.foreach { service =>
            val metric = MetricRegistry.name(request.getMethod, MetricNameUtility.safeReportingName(target.url.pattern.toString))
            service.createSummingMeterFactory(prefix).createMeter(metric).mark()
          }
        }
      }
    }

    normalize(current.request, RequestNormalizationMetricPrefix, request.getHeaderNamesScala, request.removeHeader)
    if (current.response.isEmpty) {
      filterChain.doFilter(request, servletResponse)
    } else {
      val response = new HttpServletResponseWrapper(servletResponse, MUTABLE, PASSTHROUGH)
      filterChain.doFilter(request, response)
      lazy val names = response.getHeaderNames.asScala.toSet
      normalize(current.response, ResponseNormalizationMetricPrefix, names, response.removeHeader)
      response.commitToResponse()
    }
  }

  override def doConfigurationUpdated(config: HeaderNormalizationConfig): HeaderNormalizationConfig = {
    def rule(target: ConfigTarget, blacklist: Option[HttpHeaderList], whitelist: Option[HttpHeaderList]): Option[Target] = {
      blacklist.map(BlackList -> _).orElse(whitelist.map(WhiteList -> _)).map { case (access, headers) =>
        Target(
          new RegexString(Option(target.getUriRegex).getOrElse(".*")),
          target.getHttpMethods.asScala.map(_.toString).padTo(1, AllHttpMethods).toSet,
          access,
          headers.getHeader.asScala.map(_.getId.toLowerCase(Locale.ROOT)).toSet)
      }
    }

    def direction(target: ConfigTarget, lists: RequestResponse): Option[Target] =
      rule(target, Option(lists.getBlacklist), Option(lists.getWhitelist))

    val legacy = Option(config.getHeaderFilters)
    val targets = legacy.map(_.getTarget).getOrElse(config.getTarget).asScala.toList
    if (legacy.isDefined || targets.exists(t => !t.getBlacklist.isEmpty || !t.getWhitelist.isEmpty)) {
      logger.warn("Deprecated header normalization rules. Place targets directly under header-normalization and lists inside request.")
    }

    val request = targets.flatMap { target =>
      Option(target.getRequest) match {
        case Some(lists) => direction(target, lists)
        case None =>
          // Legacy targets applied only the first list to requests.
          rule(target, target.getBlacklist.asScala.headOption, target.getWhitelist.asScala.headOption)
      }
    }
    val response = targets.flatMap(target => Option(target.getResponse).flatMap(direction(target, _)))
    rules = Rules(request, response)
    config
  }
}

object HeaderNormalizationFilter {

  val NormalizationMetricPrefix: String = MetricRegistry.name(classOf[HeaderNormalizationFilter], "Normalization")
  val RequestNormalizationMetricPrefix: String = MetricRegistry.name(NormalizationMetricPrefix, "request")
  val ResponseNormalizationMetricPrefix: String = MetricRegistry.name(NormalizationMetricPrefix, "response")

  val AllHttpMethods: String = HttpMethod.ALL.toString

  sealed trait AccessList

  object WhiteList extends AccessList

  object BlackList extends AccessList

  private case class Rules(request: Seq[Target], response: Seq[Target])

  case class Target(url: RegexString, methods: Set[String], access: AccessList, headers: Set[String]) {
    def matches(request: HttpServletRequest): Boolean =
      url =~ request.getRequestURI && (methods.contains(request.getMethod) || methods.contains(AllHttpMethods))
  }
}
