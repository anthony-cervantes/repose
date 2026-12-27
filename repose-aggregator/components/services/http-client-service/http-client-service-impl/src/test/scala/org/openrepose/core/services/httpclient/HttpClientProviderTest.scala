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

import java.net.URL
import org.scalatest.funspec.{AnyFunSpec => FunSpec}
import org.scalatest.matchers.should.Matchers
import java.nio.file.{Files, Path}
import java.util
import java.util.UUID

import com.codahale.metrics.MetricRegistry
import io.opentracing.Tracer
import io.opentracing.mock.MockTracer
import org.apache.commons.io.FileUtils
import org.apache.http.HttpHost
import org.apache.http.client.config.RequestConfig
import org.apache.http.config.{ConnectionConfig, MessageConstraints, SocketConfig}
import org.apache.http.conn.ConnectionKeepAliveStrategy
import org.apache.http.conn.ssl.TrustAllStrategy
import org.apache.http.impl.conn.PoolingHttpClientConnectionManager
import org.apache.http.impl.client.{CloseableHttpClient, HttpClientBuilder, HttpClients}
import org.apache.http.ssl.{SSLContextBuilder, SSLContexts}
import org.junit.runner.RunWith
import org.mockito.ArgumentCaptor
import org.mockito.ArgumentMatchers.{any, eq => isEq}
import org.mockito.Mockito.{verify, when}
import org.openrepose.commons.utils.opentracing.httpclient.{ReposeTracingRequestInterceptor, ReposeTracingResponseInterceptor}
import org.openrepose.core.services.httpclient.config.{Header, HeaderList, PoolConfig}
import org.openrepose.core.services.reporting.metrics.MetricsService
import org.openrepose.core.services.uriredaction.UriRedactionService
import org.scalatestplus.junit.JUnitRunner
import org.scalatestplus.mockito.MockitoSugar
import org.scalatest.BeforeAndAfterEach

import scala.jdk.CollectionConverters._
import scala.concurrent.duration._
import scala.util.Using

@RunWith(classOf[JUnitRunner])
class HttpClientProviderTest extends FunSpec with BeforeAndAfterEach with MockitoSugar with Matchers {

  final val ReposeVersion: String = "1.0.0.0"
  final val KeystorePassword: String = "password"

  final val ClientKeystore: URL = classOf[HttpClientProviderTest].getResource("/client.jks")
  final val ServerKeystore: URL = classOf[HttpClientProviderTest].getResource("/server.jks")
  final val SharedKeystore: URL = classOf[HttpClientProviderTest].getResource("/single.jks")

  var configRoot: Path = _
  var tracer: Tracer = _
  var uriRedactionService: UriRedactionService = _
  var httpClientProvider: HttpClientProvider = _
  var metricsService: MetricsService = _

  var socketConfigBuilder: SocketConfig.Builder = _
  var messageConstraintsBuilder: MessageConstraints.Builder = _
  var connectionConfigBuilder: ConnectionConfig.Builder = _
  var sslContextBuilder: SSLContextBuilder = _
  var requestConfigBuilder: RequestConfig.Builder = _
  var httpClientBuilder: HttpClientBuilder = _

  override protected def beforeEach(): Unit = {
    super.beforeEach()

    configRoot = Files.createTempDirectory("httpClientProviderTest")
    tracer = new MockTracer()
    uriRedactionService = mock[UriRedactionService]
    metricsService = mock[MetricsService]
    httpClientProvider = org.openrepose.commons.test.MockitoSpy.spyInstance(new HttpClientProvider(configRoot.toString, ReposeVersion, tracer, uriRedactionService, metricsService))

    socketConfigBuilder = org.openrepose.commons.test.MockitoSpy.spyInstance(SocketConfig.custom)
    messageConstraintsBuilder = org.openrepose.commons.test.MockitoSpy.spyInstance(MessageConstraints.custom)
    connectionConfigBuilder = org.openrepose.commons.test.MockitoSpy.spyInstance(ConnectionConfig.custom)
    sslContextBuilder = org.openrepose.commons.test.MockitoSpy.spyInstance(SSLContexts.custom)
    requestConfigBuilder = org.openrepose.commons.test.MockitoSpy.spyInstance(RequestConfig.custom)
    httpClientBuilder = org.openrepose.commons.test.MockitoSpy.spyInstance(HttpClients.custom)

    when(metricsService.getRegistry).thenReturn(mock[MetricRegistry])
    when(httpClientProvider.getSocketConfigBuilder).thenReturn(socketConfigBuilder)
    when(httpClientProvider.getMessageConstraintsBuilder).thenReturn(messageConstraintsBuilder)
    when(httpClientProvider.getConnectionConfigBuilder).thenReturn(connectionConfigBuilder)
    when(httpClientProvider.getSslContextBuilder).thenReturn(sslContextBuilder)
    when(httpClientProvider.getRequestConfigBuilder).thenReturn(requestConfigBuilder)
    when(httpClientProvider.getHttpClientBuilder).thenReturn(httpClientBuilder)
  }

  override protected def afterEach(): Unit = {
    super.afterEach()

    FileUtils.deleteQuietly(configRoot.toFile)
  }

  describe("createClient") {
    it("should map socket configuration") {
      val soTimeout = 1234
      val tcpNoDelay = false

      val clientConfig = minimalPoolConfig(
        _.setHttpSocketTimeout(soTimeout),
        _.setHttpTcpNodelay(tcpNoDelay))

      createAndClose(clientConfig)

      verify(socketConfigBuilder).setSoTimeout(soTimeout)
      verify(socketConfigBuilder).setTcpNoDelay(tcpNoDelay)
      verify(socketConfigBuilder).build
    }

    it("should map message constraint configuration") {
      val maxHeaderCount = 1024
      val maxLineLength = 4096

      val clientConfig = minimalPoolConfig(
        _.setHttpConnectionMaxHeaderCount(maxHeaderCount),
        _.setHttpConnectionMaxLineLength(maxLineLength))

      createAndClose(clientConfig)

      verify(messageConstraintsBuilder).setMaxHeaderCount(maxHeaderCount)
      verify(messageConstraintsBuilder).setMaxLineLength(maxLineLength)
      verify(messageConstraintsBuilder).build
    }

    it("should map connection configuration") {
      val bufferSize = 4096

      val clientConfig = minimalPoolConfig(
        _.setHttpSocketBufferSize(bufferSize))

      createAndClose(clientConfig)

      verify(connectionConfigBuilder).setBufferSize(bufferSize)
      verify(connectionConfigBuilder).setMessageConstraints(any[MessageConstraints])
      verify(connectionConfigBuilder).build
    }

    it("should map request configuration") {
      val connectionTimeout = 1234

      val clientConfig = minimalPoolConfig(
        _.setHttpConnectionTimeout(connectionTimeout))

      createAndClose(clientConfig)

      verify(requestConfigBuilder).setConnectTimeout(connectionTimeout)
      verify(requestConfigBuilder).build
    }

    it("should return a caching HttpClient") {
      val cacheTtl = 2500L

      val clientConfig = minimalPoolConfig(
        _.setCacheTtl(cacheTtl))

      val newClient = httpClientProvider.createClient(clientConfig)

      Using.resource(newClient.getClient)(_ shouldBe a[CachingHttpClient])
      verify(httpClientProvider).getCachingHttpClient(any[CloseableHttpClient], isEq(cacheTtl.milliseconds))
    }

    it("should return an HttpClient with a unique ID") {
      val clientConfig = minimalPoolConfig()

      val newClient = httpClientProvider.createClient(clientConfig)

      Using.resource(newClient.getClient) { _ =>
        newClient.getInstanceId shouldNot be(null)
      }
      verify(httpClientProvider).getInternalHttpClient(any[String], any[CloseableHttpClient])
    }

    it("should trust all SSL connections when no keystore is provided") {
      val clientConfig = minimalPoolConfig()

      createAndClose(clientConfig)

      verify(sslContextBuilder).loadTrustMaterial(TrustAllStrategy.INSTANCE)
      verify(sslContextBuilder).build
    }

    it("should map SSL configuration when provided a keystore that is also a truststore") {
      val clientConfig = minimalPoolConfig(
        _.setKeystoreFilename(SharedKeystore.getPath),
        _.setKeystorePassword(KeystorePassword),
        _.setKeyPassword(KeystorePassword))

      createAndClose(clientConfig)

      verify(sslContextBuilder).loadKeyMaterial(FileUtils.getFile(SharedKeystore.getPath), KeystorePassword.toCharArray, KeystorePassword.toCharArray)
      verify(sslContextBuilder).loadTrustMaterial(FileUtils.getFile(SharedKeystore.getPath), KeystorePassword.toCharArray)
      verify(sslContextBuilder).build
    }

    it("should map SSL configuration when provided a keystore separate from a truststore") {
      val clientConfig = minimalPoolConfig(
        _.setKeystoreFilename(ClientKeystore.getPath),
        _.setKeystorePassword(KeystorePassword),
        _.setKeyPassword(KeystorePassword),
        _.setTruststoreFilename(ServerKeystore.getPath),
        _.setTruststorePassword(KeystorePassword))

      createAndClose(clientConfig)

      verify(sslContextBuilder).loadKeyMaterial(FileUtils.getFile(ClientKeystore.getPath), KeystorePassword.toCharArray, KeystorePassword.toCharArray)
      verify(sslContextBuilder).loadTrustMaterial(FileUtils.getFile(ServerKeystore.getPath), KeystorePassword.toCharArray)
      verify(sslContextBuilder).build
    }

    it("should map SSL configuration when provided a relative path to a keystore") {
      val keystoreFile = FileUtils.getFile(SharedKeystore.getPath)
      val keystoreFilename = keystoreFile.getName
      FileUtils.copyFileToDirectory(keystoreFile, configRoot.toFile)

      val clientConfig = minimalPoolConfig(
        _.setKeystoreFilename(keystoreFilename),
        _.setKeystorePassword(KeystorePassword),
        _.setKeyPassword(KeystorePassword))

      createAndClose(clientConfig)

      verify(sslContextBuilder).loadKeyMaterial(FileUtils.getFile(configRoot.toFile, keystoreFilename), KeystorePassword.toCharArray, KeystorePassword.toCharArray)
      verify(sslContextBuilder).loadTrustMaterial(FileUtils.getFile(configRoot.toFile, keystoreFilename), KeystorePassword.toCharArray)
      verify(sslContextBuilder).build
    }

    it("applies pool limits to the connection manager and configures request handling") {
      val clientConfig = minimalPoolConfig(
        _.setHttpConnManagerMaxPerRoute(5),
        _.setHttpConnManagerMaxTotal(10),
        _.setHttpRouteDefaultProxy("http://example.com:80"))

      createAndClose(clientConfig)

      val manager = ArgumentCaptor.forClass(classOf[PoolingHttpClientConnectionManager])
      verify(httpClientBuilder).setConnectionManager(manager.capture())
      manager.getValue.getDefaultMaxPerRoute shouldBe 5
      manager.getValue.getMaxTotal shouldBe 10
      verify(httpClientBuilder).disableCookieManagement()
      verify(httpClientBuilder).disableRedirectHandling()
      verify(httpClientBuilder).setKeepAliveStrategy(any[ConnectionKeepAliveStrategy]())
      verify(httpClientBuilder).setDefaultRequestConfig(any[RequestConfig])
      verify(httpClientBuilder).addInterceptorLast(any[ReposeTracingRequestInterceptor])
      verify(httpClientBuilder).addInterceptorLast(any[ReposeTracingResponseInterceptor])
      verify(httpClientBuilder).setProxy(HttpHost.create("http://example.com:80"))
      verify(httpClientBuilder).build()
    }

    it("maps configured default headers to the HTTP client") {
      val headerList = new HeaderList()
      val expected = Map("Test" -> "test", "foo" -> "bar")
      expected.foreach { case (name, value) =>
        val header = new Header()
        header.setName(name)
        header.setValue(value)
        headerList.getHeader.add(header)
      }
      createAndClose(minimalPoolConfig(_.setHeaders(headerList)))

      val headers = ArgumentCaptor.forClass(classOf[util.Collection[org.apache.http.Header]])
      verify(httpClientBuilder).setDefaultHeaders(headers.capture())
      headers.getValue.asScala.map(h => h.getName -> h.getValue).toMap shouldBe expected
    }

    Seq(
      "http://example.com:80",
      "http://example.com",
      "example.com:80",
      "example.com"
    ).foreach { proxy =>
      it(s"should successfully create a client for valid proxy URI $proxy") {
        val clientConfig = minimalPoolConfig(
          _.setHttpRouteDefaultProxy(proxy))

        createAndClose(clientConfig)
      }
    }

    Seq(
      "http://example.com:abc"
    ).foreach { proxy =>
      it(s"should fail to create a client for invalid proxy URI $proxy") {
        val clientConfig = minimalPoolConfig(
          _.setHttpRouteDefaultProxy(proxy))

        an [IllegalArgumentException] should be thrownBy createAndClose(clientConfig)
      }
    }
  }

  private def createAndClose(config: PoolConfig): Unit =
    httpClientProvider.createClient(config).getClient.close()

  private def minimalPoolConfig(configurations: PoolConfig => Unit*): PoolConfig = {
    val config = new PoolConfig()
    config.setId(UUID.randomUUID.toString)
    configurations.foreach(_(config))
    config
  }
}
