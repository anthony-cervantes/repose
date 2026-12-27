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

import jakarta.servlet.http.{HttpServlet, HttpServletRequest, HttpServletResponse}
import org.eclipse.jetty.ee11.servlet.ServletContextHandler
import org.eclipse.jetty.http.HttpHeader
import org.eclipse.jetty.server.{Request, RequestLog}
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.{any, anyBoolean}
import org.mockito.Mockito.{never, verify, when}
import org.openrepose.core.container.config.SslConfiguration
import org.openrepose.core.spring.{CoreSpringProvider, ReposeSpringProperties}
import org.openrepose.valve.SpringContextResetter
import org.openrepose.valve.jetty.ReposeJettyServer.ServerInitializationException
import org.scalatest.BeforeAndAfterAll
import org.scalatest.funspec.AnyFunSpec
import org.scalatest.matchers.should.Matchers
import org.scalatestplus.junit.JUnitRunner
import org.scalatestplus.mockito.MockitoSugar

@RunWith(classOf[JUnitRunner])
class ReposeJettyServerTest extends AnyFunSpec with Matchers with MockitoSugar with BeforeAndAfterAll {
  private val provider = CoreSpringProvider.getInstance()
  private val httpPort = Some(10234)
  private val httpsPort = Some(10235)
  private val sslConfig = {
    val ssl = new SslConfiguration()
    ssl.setKeyPassword("password")
    ssl.setKeystoreFilename(new java.io.File(getClass.getResource("/valveTesting/sslTesting/server.jks").toURI).getAbsolutePath)
    ssl.setKeystorePassword("password")
    Some(ssl)
  }

  override protected def beforeAll(): Unit = {
    super.beforeAll()
    SpringContextResetter.resetContext()
    provider.initializeCoreContext("/config/root", false)
  }

  override protected def afterAll(): Unit = {
    try SpringContextResetter.resetContext()
    finally super.afterAll()
  }

  private def withServer(http: Option[Int] = httpPort,
                         https: Option[Int] = None,
                         ssl: Option[SslConfiguration] = None,
                         idleTimeout: Option[Long] = None,
                         listener: HttpLoggingServiceChannelListener = null,
                         log: RequestLog = null)(check: ReposeJettyServer => Unit): Unit = {
    val node = provider.getNodeContext("le_node_id")
    try {
      val repose = new ReposeJettyServer(node, "le_node_id", http, https, ssl, idleTimeout, listener, log, testMode = true)
      try check(repose)
      finally repose.shutdown()
    } finally {
      if (node.isActive) node.close()
    }
  }

  Seq(("HTTP", httpPort, None, None), ("HTTPS", None, httpsPort, sslConfig)).foreach {
    case (name, http, https, ssl) =>
      it(s"configures one $name connector with the default idle timeout") {
        withServer(http, https, ssl) { repose =>
          repose.server.getConnectors should have size 1
          repose.server.getConnectors.head.getIdleTimeout shouldBe 30000L
        }
      }

      it(s"registers the $name listener and request log") {
        val listener = mock[HttpLoggingServiceChannelListener]
        val log = mock[RequestLog]
        withServer(http, https, ssl, listener = listener, log = log) { repose =>
          repose.server.getConnectors should have size 1
          repose.server.getHandler.asInstanceOf[ServletContextHandler].getEventListeners should contain(listener)
          repose.server.getRequestLog shouldBe log
        }
      }
  }

  it("can listen on HTTP and HTTPS together") {
    withServer(httpPort, httpsPort, sslConfig) { repose =>
      repose.server.getConnectors should have size 2
      repose.httpConnector shouldBe defined
      repose.httpsConnector shouldBe defined
    }
  }

  it("applies the configured idle timeout to both connectors") {
    withServer(httpPort, httpsPort, sslConfig, Some(10236L)) { repose =>
      repose.server.getConnectors.map(_.getIdleTimeout).toList shouldBe List(10236L, 10236L)
    }
  }

  it("accepts encoded slashes while rejecting other ambiguous paths") {
    withServer(listener = mock[HttpLoggingServiceChannelListener]) { repose =>
      val context = repose.server.getHandler.asInstanceOf[ServletContextHandler]
      context.getServletHandler.setFilterMappings(Array.empty[org.eclipse.jetty.ee11.servlet.FilterMapping])
      context.getServletHandler.setFilters(Array.empty[org.eclipse.jetty.ee11.servlet.FilterHolder])
      context.getServletHandler.getServlets.head.setServlet(new HttpServlet {
        override def doGet(request: HttpServletRequest, response: HttpServletResponse): Unit = {
          response.getWriter.write(request.getPathInfo)
        }
      })

      val client = java.net.http.HttpClient.newHttpClient()
      try {
        repose.start()
        val port = repose.httpConnector.get.getLocalPort
        def get(path: String): java.net.http.HttpResponse[String] = {
          val request = java.net.http.HttpRequest.newBuilder(java.net.URI.create(s"http://localhost:$port$path")).build()
          client.send(request, java.net.http.HttpResponse.BodyHandlers.ofString())
        }

        val encodedSlash = get("/servers/abc/instances%2F123")
        encodedSlash.statusCode() shouldBe 200
        encodedSlash.body() shouldBe "/servers/abc/instances/123"
        get("/servers/%2e%2e/private").statusCode() shouldBe 400
        get("/healthy").statusCode() shouldBe 200
      } finally client.close()
    }
  }

  it("requires SSL configuration for HTTPS") {
    intercept[ServerInitializationException] {
      withServer(None, httpsPort)(_ => fail("HTTPS started without a keystore"))
    }
  }

  it("requires an HTTP or HTTPS port") {
    intercept[ServerInitializationException] {
      withServer(http = None)(_ => fail("Started without a connector"))
    }
  }

  it("uses an error handler that only sets the cache-control header") {
    val request = mock[Request]
    val response = mock[org.eclipse.jetty.server.Response]
    val headers = org.eclipse.jetty.http.HttpFields.build()
    val callback = mock[org.eclipse.jetty.util.Callback]
    when(request.getMethod).thenReturn("GET")
    when(response.getStatus).thenReturn(400)
    when(response.getHeaders).thenReturn(headers)
    withServer(httpPort, httpsPort, sslConfig, Some(10236L)) { repose =>
      val errorHandler = repose.server.getErrorHandler.asInstanceOf[org.eclipse.jetty.server.handler.ErrorHandler]
      errorHandler.handle(request, response, callback) shouldBe true
      verify(callback).succeeded()
      headers.get(HttpHeader.CACHE_CONTROL) shouldBe errorHandler.getCacheControl
      verify(response, never).write(anyBoolean(), any[java.nio.ByteBuffer](), any[org.eclipse.jetty.util.Callback]())
    }
  }

  it("stops Jetty and closes both Spring contexts") {
    withServer() { server =>
      server.start()
      server.nodeContext.isActive shouldBe true
      server.nodeContext.isRunning shouldBe true

      server.shutdown()
      server.server.isRunning shouldBe false
      server.nodeContext.isActive shouldBe false
      server.nodeContext.isRunning shouldBe false
      server.appContext.isActive shouldBe false
      server.appContext.isRunning shouldBe false
    }
  }

  it("creates a fresh active application context before accepting traffic") {
    withServer() { server =>
      server.server.isRunning shouldBe false
      server.appContext.isActive shouldBe true
      server.appContext.isRunning shouldBe true
      server.start()
      server.server.isRunning shouldBe true
      server.appContext.isActive shouldBe true
      server.appContext.isRunning shouldBe true
    }
  }

  it("cannot start a shut down server") {
    withServer() { server =>
      server.start()
      server.shutdown()
      intercept[IllegalStateException](server.start())
    }
  }

  it("inherits node and core Spring properties") {
    import ReposeSpringProperties.CORE._
    import ReposeSpringProperties.NODE._

    withServer() { server =>
      val properties = Map(NODE_ID -> "le_node_id", CONFIG_ROOT -> "/config/root", INSECURE -> "false")
      properties.foreach { case (key, value) =>
        val name = ReposeSpringProperties.stripSpringValueStupidity(key)
        server.appContext.getEnvironment.getProperty(name) shouldBe value
      }
    }
  }
}
