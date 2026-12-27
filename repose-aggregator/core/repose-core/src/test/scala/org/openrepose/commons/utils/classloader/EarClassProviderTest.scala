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
package org.openrepose.commons.utils.classloader

import java.io.File
import java.net.URLClassLoader
import java.nio.file.attribute.FileTime
import java.util.zip.{ZipEntry, ZipOutputStream}
import org.scalatest.funspec.{AnyFunSpec => FunSpec}
import org.scalatest.matchers.should.Matchers
import java.nio.file.Files

import com.typesafe.config.ConfigFactory
import jakarta.servlet.Filter
import org.apache.commons.io.FileUtils
import org.apache.logging.log4j.core.LoggerContext
import org.apache.logging.log4j.core.test.appender.ListAppender
import org.apache.logging.log4j.{Level, LogManager}
import org.junit.runner.RunWith
import org.openrepose.core.spring.CoreSpringProvider
import org.scalatestplus.junit.JUnitRunner

import org.springframework.context.annotation.AnnotationConfigApplicationContext

import scala.util.Using

@RunWith(classOf[JUnitRunner])
class EarClassProviderTest extends FunSpec with Matchers {

  def logContext: LoggerContext = LogManager.getContext(false).asInstanceOf[LoggerContext]
  def appender: ListAppender = logContext.getConfiguration.getAppender("List0").asInstanceOf[ListAppender]
  val testProps = ConfigFactory.load("test.properties")
  val version = testProps.getString("earFilesVersion")
  val earFile = getEarFile("core-test-filter-bundle")

  def getEarFile(name: String): File = {
    new File(testProps.getString("earFilesLocation"), s"$name-$version.ear")
  }

  private def unpackedArtifact(f: EarClassProvider => Unit): Unit = withArtifact(earFile)(f)

  private def withArtifact(archive: File)(check: EarClassProvider => Unit): Unit = withTempDir { root =>
    val provider = new EarClassProvider(archive, root)
    Using.resource(provider.getClassLoader().asInstanceOf[URLClassLoader])(_ => check(provider))
  }

  private def unpack(archive: File, destination: File): Unit = {
    new EarClassProvider(archive, destination).getClassLoader().asInstanceOf[URLClassLoader].close()
  }

  def withTempDir(f: File => Unit): Unit = {
    val root = Files.createTempDirectory("earUnpackRoot").toFile
    try f(root)
    finally FileUtils.deleteDirectory(root)
  }

  it("unpacks the library and web fragment") {
    unpackedArtifact { provider =>
      library(provider.outputDir).toFile should exist
      new File(provider.outputDir, "WEB-INF/web-fragment.xml") should exist
    }
  }

  it("reports an invalid archive and logs a warning") {
    withTempDir { root =>
      val invalid = Files.writeString(root.toPath.resolve("invalid.ear"), "invalid archive")
      appender.clear()
      intercept[EarProcessingException](unpack(invalid.toFile, root))
      appender.getEvents.size() shouldBe 1
      appender.getEvents.get(0).getLevel shouldBe Level.WARN
    }
  }

  it("rejects an output path occupied by a regular file") {
    withTempDir { root =>
      val destination = Files.createFile(root.toPath.resolve("not-a-directory"))
      intercept[EarProcessingException](unpack(earFile, destination.toFile))
    }
  }

  it("reports a missing EAR file") {
    withTempDir { root =>
      intercept[EarProcessingException](unpack(new File(root, "missing.ear"), root))
    }
  }

  it("reports a missing parent deployment directory") {
    withTempDir { root =>
      intercept[EarProcessingException](unpack(earFile, new File(root, "missing/app")))
    }
  }

  it("extracts nested entries without explicit ZIP directories") {
    withTempDir { root =>
      val archive = root.toPath.resolve("nested.ear")
      val target = new File(root, "deployment")
      Using.resource(new ZipOutputStream(Files.newOutputStream(archive))) { zip =>
        zip.putNextEntry(new ZipEntry("WEB-INF/metadata.txt"))
        zip.write("metadata".getBytes(java.nio.charset.StandardCharsets.UTF_8))
        zip.closeEntry()
      }
      unpack(archive.toFile, target)
      val metadata = target.toPath.resolve("WEB-INF/metadata.txt")
      Files.readString(metadata) shouldBe "metadata"
      verifyUnchanged(metadata)(unpack(archive.toFile, target))
    }
  }

  private val firstFilter = "org.openrepose.filters.core.test.TestFilter"

  it("loads bundled classes without exposing them to the parent class loader") {
    unpackedArtifact { provider =>
      intercept[ClassNotFoundException](Class.forName(firstFilter))
      provider.getClassLoader().loadClass(firstFilter).getName shouldBe firstFilter
      intercept[ClassNotFoundException](Class.forName(firstFilter))
    }
  }

  it("reports classes missing from both the EAR and its parent") {
    unpackedArtifact { provider =>
      intercept[ClassNotFoundException](provider.getClassLoader().loadClass("missing.Filter"))
    }
  }

  it("isolates classes from separate EARs") {
    val secondFilter = "org.openrepose.filters.second.SecondFilter"
    unpackedArtifact { first =>
      withArtifact(getEarFile("second-filter-bundle")) { second =>
        intercept[ClassNotFoundException](Class.forName(firstFilter))
        intercept[ClassNotFoundException](Class.forName(secondFilter))
        first.getClassLoader().loadClass(firstFilter).getName shouldBe firstFilter
        second.getClassLoader().loadClass(secondFilter).getName shouldBe secondFilter
        intercept[ClassNotFoundException](second.getClassLoader().loadClass(firstFilter))
        intercept[ClassNotFoundException](first.getClassLoader().loadClass(secondFilter))
      }
    }
  }

  it("finds the web fragment") {
    unpackedArtifact { provider =>
      provider.getClassLoader().getResource("WEB-INF/web-fragment.xml") should not be null
    }
  }

  it("reads the application name and registered filters") {
    unpackedArtifact { provider =>
      val descriptor = provider.getEarDescriptor()
      descriptor.getApplicationName shouldBe "core-test-filter-bundle"
      descriptor.getRegisteredFilters.keySet() should contain("test-filter")
    }
  }

  Seq("busted-application-name-ear", "busted-web-fragment-ear").foreach { name =>
    it(s"rejects invalid metadata in $name") {
      withArtifact(getEarFile(name)) { provider =>
        intercept[EarProcessingException](provider.getEarDescriptor())
      }
    }
  }

  it("creates a Spring filter context with the EAR loader and the core context as parent") {
    unpackedArtifact { provider =>
      Using.resource(new AnnotationConfigApplicationContext()) { parent =>
        parent.refresh()
        val loader = provider.getClassLoader()
        val beanClass = loader.loadClass(firstFilter).asSubclass(classOf[Filter])
        Using.resource(CoreSpringProvider.getContextForFilter(parent, loader, firstFilter, "TestFilterContext")) { context =>
          context.getParent shouldBe parent
          context.getDisplayName shouldBe "TestFilterContext"
          context.getBean(beanClass).getClass.getClassLoader shouldBe loader
        }
        intercept[ClassNotFoundException] {
          CoreSpringProvider.getContextForFilter(parent, getClass.getClassLoader, firstFilter, "WrongLoader")
        }
      }
    }
  }

  private def library(root: File) = root.toPath.resolve(s"lib/core-test-filter-$version.jar")

  it("repairs a file of the correct size but with an invalid checksum") {
    withTempDir { root =>
      val artifact = library(root)
      unpack(earFile, root)
      val original = Files.readAllBytes(artifact)
      val changed = original.clone()
      changed(0) = (changed(0) ^ 0xff).toByte
      Files.write(artifact, changed)
      unpack(earFile, root)
      Files.readAllBytes(artifact) shouldBe original
    }
  }

  it("leaves an already valid file untouched") {
    withTempDir { root =>
      val artifact = library(root)
      unpack(earFile, root)
      verifyUnchanged(artifact)(unpack(earFile, root))
    }
  }

  private def verifyUnchanged(path: java.nio.file.Path)(action: => Unit): Unit = {
    Files.setLastModifiedTime(path, FileTime.fromMillis(946684800000L))
    val previous = Files.getLastModifiedTime(path)
    action
    Files.getLastModifiedTime(path) shouldBe previous
  }
}
