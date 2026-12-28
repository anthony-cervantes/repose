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

import java.io._
import java.net.{URL, URLClassLoader}
import java.nio.channels.{Channels, FileChannel}
import java.nio.file.StandardOpenOption.{CREATE, READ, WRITE}
import java.nio.file.attribute.BasicFileAttributes
import java.nio.file.{FileVisitResult, Files, Path, SimpleFileVisitor}
import java.util.zip.{CRC32, CheckedInputStream, ZipEntry, ZipFile}

import com.oracle.javaee6.{ApplicationType, FilterType, ObjectFactory, WebFragmentType}
import jakarta.xml.bind.JAXBContext
import org.openrepose.commons.config.parser.jaxb.JaxbConfigurationParser
import org.openrepose.commons.config.resource.impl.BufferedURLConfigurationResource
import org.slf4j.LoggerFactory

import scala.jdk.CollectionConverters._
import scala.util.Using

object EarClassProvider {
  val jaxbContext = JAXBContext.newInstance(classOf[ObjectFactory])
}

class EarClassProvider(earFile: File, val outputDir: File) {

  /**
    * Calls unpack, and gets you a new classloader for all the items in this ear file
    */
  private lazy val computeClassLoader: ClassLoader = {
    unpack()

    val urls = Array.newBuilder[URL]

    Files.walkFileTree(outputDir.toPath(), new SimpleFileVisitor[Path] {
      override def visitFile(file: Path, attrs: BasicFileAttributes): FileVisitResult = {
        if (file.toString.endsWith(".jar")) {
          urls += file.toUri.toURL
        }
        super.visitFile(file, attrs)
      }

      override def postVisitDirectory(dir: Path, exc: IOException): FileVisitResult = {
        urls += dir.toUri.toURL
        super.postVisitDirectory(dir, exc)
      }
    })

    URLClassLoader.newInstance(urls.result(), getClass.getClassLoader)
  }

  private def readDescriptor[T](path: String, target: Class[T]): T = {
    val url = Option(computeClassLoader.getResource(path)).getOrElse {
      throw new EarProcessingException(s"Missing $path in ${earFile.getName}")
    }
    val parser = new JaxbConfigurationParser[T](target, EarClassProvider.jaxbContext, null)
    parser.read(new BufferedURLConfigurationResource(url))
  }

  private lazy val computeEarDescriptor: EarDescriptor = {
    val application = readDescriptor("META-INF/application.xml", classOf[ApplicationType])
    val appName = Option(application).flatMap(app => Option(app.getApplicationName))
      .flatMap(name => Option(name.getValue)).filter(_.trim.nonEmpty)
      .getOrElse(throw new EarProcessingException(s"Missing application name in ${earFile.getName}"))

    val webFragment = readDescriptor("WEB-INF/web-fragment.xml", classOf[WebFragmentType])
    val filterMap = (for {
      fragment <- Option(webFragment).iterator
      elements <- Option(fragment.getNameOrDescriptionAndDisplayName).iterator
      element <- elements.asScala if element.getDeclaredType == classOf[FilterType]
      filter = element.getValue.asInstanceOf[FilterType]
      name <- Option(filter.getFilterName) if filter.getFilterClass != null
      value <- Option(name.getValue)
    } yield value -> filter).toMap

    if (filterMap.isEmpty) {
      throw new EarProcessingException(s"No usable filters in ${earFile.getName}")
    }
    new EarDescriptor(appName, filterMap.asJava)
  }

  val log = LoggerFactory.getLogger(classOf[EarClassProvider])

  @throws(classOf[EarProcessingException])
  def getClassLoader(): ClassLoader = computeClassLoader

  @throws(classOf[EarProcessingException])
  def getEarDescriptor(): EarDescriptor = computeEarDescriptor

  private def unpack(): Unit = {
    try {
      if (!outputDir.mkdir() && !outputDir.isDirectory) {
        throw new IOException(s"Unable to create deployment directory $outputDir")
      }
      val root = outputDir.toPath.toAbsolutePath.normalize()
      // The central directory has checksums even when the local entry headers do not.
      Using.resource(new ZipFile(earFile)) { archive =>
        archive.entries().asScala.foreach { entry =>
          val target = root.resolve(entry.getName).normalize()
          if (!target.startsWith(root)) throw new IOException(s"Invalid EAR entry: ${entry.getName}")
          if (entry.isDirectory) Files.createDirectories(target)
          else {
            Files.createDirectories(target.getParent)
            unpackFile(archive, entry, target)
          }
        }
      }
    } catch {
      case e: Exception =>
        log.warn("Error during ear extraction! Partial extraction at {}", outputDir.getAbsolutePath)
        throw new EarProcessingException("Unable to fully extract file", e)
    }
  }

  private def unpackFile(archive: ZipFile, entry: ZipEntry, target: Path): Unit = {
    Using.resource(FileChannel.open(target, CREATE, READ, WRITE)) { file =>
      Using.resource(file.lock()) { _ =>
        val current = file.size() == entry.getSize &&
          copyAndChecksum(Channels.newInputStream(file), OutputStream.nullOutputStream()) == entry.getCrc
        if (!current) {
          file.truncate(0)
          val crc = Using.resource(archive.getInputStream(entry)) { source =>
            copyAndChecksum(source, Channels.newOutputStream(file))
          }
          if (crc != entry.getCrc || file.size() != entry.getSize) {
            throw new IOException(s"Invalid EAR entry contents: ${entry.getName}")
          }
          file.force(false)
        }
      }
    }
  }

  private def copyAndChecksum(source: InputStream, destination: OutputStream): Long = {
    val crc = new CRC32()
    new CheckedInputStream(source, crc).transferTo(destination)
    crc.getValue
  }
}
