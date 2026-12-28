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
package org.openrepose.core.services.logging

import java.nio.file.attribute.FileTime
import java.nio.file.{Files, Path}
import org.apache.commons.io.FileUtils
import org.apache.logging.log4j.LogManager
import org.apache.logging.log4j.core.LoggerContext
import org.apache.logging.log4j.core.config.ConfigurationFactory.CONFIGURATION_FILE_PROPERTY
import org.apache.logging.log4j.core.test.appender.ListAppender
import org.apache.logging.log4j.status.StatusLogger
import org.junit.runner.RunWith
import org.openrepose.core.services.config.ConfigurationService
import org.scalatest.concurrent.Eventually
import org.scalatest.funspec.AnyFunSpec
import org.scalatest.matchers.should.Matchers
import org.scalatest.time.{Millis, Seconds, Span}
import org.scalatestplus.junit.JUnitRunner
import org.scalatestplus.mockito.MockitoSugar
import org.slf4j.LoggerFactory

import scala.io.Source
import scala.jdk.CollectionConverters._
import scala.util.Using

@RunWith(classOf[JUnitRunner])
class LoggingServiceImplTest extends AnyFunSpec with Matchers with MockitoSugar with Eventually {
  private val logger = LoggerFactory.getLogger(classOf[LoggingServiceImplTest])

  private def withService(check: (LoggingServiceImpl, LoggerContext, Path) => Unit): Unit = {
    val context = LogManager.getContext(false).asInstanceOf[LoggerContext]
    val previous = Option(System.getProperty(CONFIGURATION_FILE_PROPERTY))
    val root = Files.createTempDirectory(Path.of("."), "logging-")
    try check(new LoggingServiceImpl(mock[ConfigurationService]), context, root)
    finally {
      previous match {
        case Some(value) => System.setProperty(CONFIGURATION_FILE_PROPERTY, value)
        case None => System.clearProperty(CONFIGURATION_FILE_PROPERTY)
      }
      try context.reconfigure()
      finally {
        StatusLogger.getLogger.reset()
        FileUtils.deleteDirectory(root.toFile)
      }
    }
  }

  private def appender(context: LoggerContext, name: String): ListAppender = {
    val result = context.getConfiguration.getAppender(name).asInstanceOf[ListAppender]
    result should not be null
    result
  }

  private def messages(list: ListAppender): List[String] =
    list.getEvents.asScala.iterator.map(_.getMessage.getFormattedMessage).toList

  private def writeMessages(label: String): Unit = {
    logger.error(s"$label error")
    logger.warn(s"$label warning")
    logger.info(s"$label info")
    logger.debug(s"$label debug")
    logger.trace(s"$label trace")
  }

  private def verifyLevels(list: ListAppender, label: String, expected: String*): Unit = {
    list.clear()
    writeMessages(label)
    messages(list) shouldBe expected.map(level => s"$label $level")
  }

  Seq("xml", "json", "yaml").foreach { ext =>
    describe(s"$ext logging configuration") {
      def write(file: Path, name: String, level: String): Path = {
        val template = Using.resource(Source.fromResource(s"LoggingServiceImplTest/log4j2-template.$ext"))(_.mkString)
        Files.writeString(file, template.replace("@name@", name).replace("@level@", level))
      }

      def first(root: Path): Path = write(root.resolve(s"first.$ext"), "List1", "warn")
      def second(root: Path): Path = write(root.resolve(s"second.$ext"), "List2", "debug")

      Seq("file URL", "relative path", "absolute path").foreach { kind =>
        it(s"loads a $kind and applies the configured log threshold") {
          withService { (service, context, root) =>
            val file = first(root)
            val path = kind match {
              case "file URL" => file.toUri.toString
              case "relative path" => file.toString
              case "absolute path" => file.toAbsolutePath.toString
            }
            service.updateLoggingConfiguration(path)
            val list = appender(context, "List1")
            messages(list).exists(_.contains("LEVEL LOG STATEMENT")) shouldBe false
            verifyLevels(list, "initial", "error", "warning")
          }
        }
      }

      it("falls back to the default configuration when the first file is missing") {
        withService { (service, context, root) =>
          service.updateLoggingConfiguration(root.resolve(s"missing.$ext").toString)
          messages(appender(context, "ListDefault")).exists(_.contains("ERROR FALLING BACK TO THE DEFAULT LOGGING CONFIGURATION")) shouldBe true
        }
      }

      it("switches to a second file without sending messages to the old appender") {
        withService { (service, context, root) =>
          service.updateLoggingConfiguration(first(root).toUri.toString)
          val old = appender(context, "List1")
          verifyLevels(old, "first", "error", "warning")
          service.updateLoggingConfiguration(second(root).toUri.toString)
          verifyLevels(appender(context, "List2"), "second", "error", "warning", "info", "debug")
          messages(old) shouldBe List("first error", "first warning")
        }
      }

      Seq("null", "same path").foreach { value =>
        it(s"keeps the active configuration for $value") {
          withService { (service, context, root) =>
            val path = second(root).toString
            service.updateLoggingConfiguration(path)
            val list = appender(context, "List2")
            list.clear()
            service.updateLoggingConfiguration(if (value == "null") null else path)
            val expected = if (value == "null") "Requested to reload a NULL configuration."
              else s"Requested to reload the same configuration: $path"
            messages(list) should contain(expected)
            appender(context, "List2") should be theSameInstanceAs list
          }
        }
      }

      Seq("http://www.example.com/", "https://www.example.com/", "ftp://www.example.com/", "jar://", "classpath:///").foreach { prefix =>
        it(s"keeps the active configuration for an invalid $prefix URL") {
          withService { (service, context, root) =>
            service.updateLoggingConfiguration(first(root).toUri.toString)
            val list = appender(context, "List1")
            val url = s"$prefix$ext-missing.$ext"
            service.updateLoggingConfiguration(url)
            messages(list) should contain(s"An attempt was made to switch to an invalid Logging Configuration file: $url")
            appender(context, "List1") should be theSameInstanceAs list
          }
        }
      }

      it("reloads a modified file") {
        withService { (service, context, root) =>
          val file = first(root)
          Files.setLastModifiedTime(file, FileTime.fromMillis(System.currentTimeMillis() - 10000))
          service.updateLoggingConfiguration(file.toUri.toString)
          val old = appender(context, "List1")
          verifyLevels(old, "initial", "error", "warning")
          write(file, "List2", "debug")
          eventually(timeout(Span(40, Seconds)), interval(Span(100, Millis))) {
            verifyLevels(appender(context, "List2"), "reloaded", "error", "warning", "info", "debug")
          }
          messages(old) shouldBe List("initial error", "initial warning")
        }
      }
    }
  }
}
