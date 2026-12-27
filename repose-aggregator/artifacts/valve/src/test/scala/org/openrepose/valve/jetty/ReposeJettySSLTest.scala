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

import java.io.IOException
import java.nio.charset.StandardCharsets.US_ASCII
import java.nio.file.Paths
import javax.net.ssl.{SSLContext, SSLHandshakeException, SSLSocket}

import org.apache.http.client.methods.HttpGet
import org.apache.http.conn.ssl.{NoopHostnameVerifier, SSLConnectionSocketFactory, TrustSelfSignedStrategy}
import org.apache.http.impl.client.HttpClients
import org.apache.http.ssl.SSLContexts
import org.junit.runner.RunWith
import org.openrepose.core.container.config.{SslCipherConfiguration, SslConfiguration, SslProtocolConfiguration}
import org.openrepose.core.spring.CoreSpringProvider
import org.openrepose.valve.SpringContextResetter
import org.scalatest.BeforeAndAfterAll
import org.scalatest.funspec.AnyFunSpec
import org.scalatest.matchers.should.Matchers
import org.scalatestplus.junit.JUnitRunner

import scala.jdk.CollectionConverters._
import scala.util.Using

@RunWith(classOf[JUnitRunner])
class ReposeJettySSLTest extends AnyFunSpec with Matchers with BeforeAndAfterAll {
  private val provider = CoreSpringProvider.getInstance()
  private val defaultEnabledCiphers = SSLContext.getDefault.createSSLEngine().getEnabledCipherSuites.toList
  private val sslContext = SSLContexts.custom().loadTrustMaterial(TrustSelfSignedStrategy.INSTANCE).build()

  override protected def beforeAll(): Unit = {
    super.beforeAll()
    SpringContextResetter.resetContext()
    val keystore = Paths.get(getClass.getResource("/valveTesting/sslTesting/server.jks").toURI)
    provider.initializeCoreContext(keystore.getParent.toString, false)
  }

  override protected def afterAll(): Unit = {
    try SpringContextResetter.resetContext()
    finally super.afterAll()
  }

  private def withServer(config: SslConfiguration)(check: Int => Unit): Unit = {
    val node = provider.getNodeContext("node")
    val repose = new ReposeJettyServer(node, "node", None, Some(0), Some(config), None, null, null, testMode = true)
    try {
      repose.start()
      check(repose.runningHttpsPort)
    } finally repose.shutdown()
  }

  private def sslConfig(includedProtocols: List[String] = Nil,
                        excludedProtocols: List[String] = Nil,
                        includedCiphers: List[String] = Nil,
                        excludedCiphers: List[String] = Nil,
                        tlsRenegotiation: Boolean = true): SslConfiguration = {
    def ciphers(values: List[String]): SslCipherConfiguration = {
      val config = new SslCipherConfiguration()
      config.getCipher.addAll(values.asJava)
      config
    }

    def protocols(values: List[String]): SslProtocolConfiguration = {
      val config = new SslProtocolConfiguration()
      config.getProtocol.addAll(values.asJava)
      config
    }

    val config = new SslConfiguration()
    config.setKeyPassword("password")
    config.setKeystoreFilename("server.jks")
    config.setKeystorePassword("password")
    config.setExcludedCiphers(ciphers(excludedCiphers))
    config.setIncludedCiphers(ciphers(includedCiphers))
    config.setExcludedProtocols(protocols(excludedProtocols))
    config.setIncludedProtocols(protocols(includedProtocols))
    config.setTlsRenegotiationAllowed(tlsRenegotiation)
    config
  }

  private def selectiveRequest(port: Int, protocols: Array[String] = null, ciphers: Array[String] = null): Unit = {
    val factory = new SSLConnectionSocketFactory(sslContext, protocols, ciphers, NoopHostnameVerifier.INSTANCE)
    Using.resource(HttpClients.custom().setSSLSocketFactory(factory).build()) { client =>
      client.execute(new HttpGet(s"https://localhost:$port")).close()
    }
  }

  it("creates a jetty server excluding a list of protocols") {
    withServer(sslConfig(excludedProtocols = List("TLSv1"))) { port =>
      intercept[SSLHandshakeException] {
        selectiveRequest(port, Array("TLSv1"))
      }
      selectiveRequest(port, Array("TLSv1.2"))
    }
  }

  it("creates a jetty server including only a list of protocols") {
    withServer(sslConfig(includedProtocols = List("TLSv1.2", "TLSv1.3"))) { port =>
      intercept[SSLHandshakeException] {
        selectiveRequest(port, Array("TLSv1"))
      }
      selectiveRequest(port, Array("TLSv1.3"))
      selectiveRequest(port, Array("TLSv1.2"))
    }
  }

  it("creates a jetty server excluding a list of ciphers") {
    withServer(sslConfig(excludedCiphers = List(defaultEnabledCiphers.head))) { port =>
      intercept[SSLHandshakeException] {
        selectiveRequest(port, ciphers = Array(defaultEnabledCiphers.head))
      }
    }
  }

  it("creates a jetty server including only a list of ciphers") {
    withServer(sslConfig(includedCiphers = List(defaultEnabledCiphers.head))) { port =>
      intercept[SSLHandshakeException] {
        selectiveRequest(port, ciphers = Array(defaultEnabledCiphers.tail.head))
      }
    }
  }

  private def withTls12Socket(port: Int)(test: SSLSocket => Unit): Unit = {
    val socket = sslContext.getSocketFactory.createSocket("localhost", port).asInstanceOf[SSLSocket]
    socket.setEnabledProtocols(Array("TLSv1.2"))
    socket.setSoTimeout(5000)
    try {
      socket.startHandshake()
      test(socket)
    } finally socket.close()
  }

  private def requestAfterRenegotiation(socket: SSLSocket): Int = {
    try {
      socket.startHandshake()
      socket.getOutputStream.write("GET / HTTP/1.0\r\nHost: localhost\r\n\r\n".getBytes(US_ASCII))
      socket.getOutputStream.flush()
      socket.getInputStream.read()
    } catch {
      case timeout: java.net.SocketTimeoutException => throw timeout
      case _: IOException => -1
    }
  }

  it("creates a jetty server that does not allow TLS renegotiation") {
    withServer(sslConfig(includedProtocols = List("TLSv1.2"), tlsRenegotiation = false)) { port =>
      withTls12Socket(port) { socket => requestAfterRenegotiation(socket) shouldBe -1 }
    }
  }

  it("creates a jetty server that does allow TLS renegotiation") {
    withServer(sslConfig(includedProtocols = List("TLSv1.2"), tlsRenegotiation = true)) { port =>
      withTls12Socket(port) { socket => requestAfterRenegotiation(socket) shouldBe 'H'.toInt }
    }
  }

  it("excludes ciphers via regular expression") {
    withServer(sslConfig(excludedCiphers = List(".*TLS.*128.*"))) { port =>
      val (excludedCiphers, includedCiphers) = defaultEnabledCiphers.partition(_.matches(".*TLS.*128.*"))
      intercept[SSLHandshakeException] {
        selectiveRequest(port, ciphers = excludedCiphers.toArray)
      }
      selectiveRequest(port, ciphers = includedCiphers.toArray)
    }
  }

  it("includes ciphers via regular expression") {
    withServer(sslConfig(includedCiphers = List(".*TLS.*128.*"))) { port =>
      val (includedCiphers, excludedCiphers) = defaultEnabledCiphers.partition(_.matches(".*TLS.*128.*"))
      intercept[SSLHandshakeException] {
        selectiveRequest(port, ciphers = excludedCiphers.toArray)
      }
      selectiveRequest(port, ciphers = includedCiphers.toArray)
    }
  }
}
