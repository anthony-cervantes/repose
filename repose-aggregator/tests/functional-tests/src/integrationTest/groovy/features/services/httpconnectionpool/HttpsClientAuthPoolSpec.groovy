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
package features.services.httpconnectionpool

import org.apache.http.client.methods.HttpGet
import org.apache.http.impl.client.HttpClients
import org.eclipse.jetty.http.HttpVersion
import org.eclipse.jetty.server.*
import org.eclipse.jetty.util.Callback
import org.eclipse.jetty.util.ssl.SslContextFactory
import org.openrepose.framework.test.ReposeValveTest
import org.openrepose.framework.test.mocks.MockIdentityV2Service
import org.rackspace.deproxy.Deproxy
import spock.lang.Shared

import jakarta.servlet.http.HttpServletResponse
import java.nio.ByteBuffer
import java.nio.charset.StandardCharsets

abstract class HttpsClientAuthPoolSpec extends ReposeValveTest {
    private static final byte[] RESPONSE = 'Origin response'.getBytes(StandardCharsets.UTF_8)
    private static final String CONTENT_TYPE = 'text/plain;charset=utf-8'

    @Shared
    private Server server
    @Shared
    private MockIdentityV2Service identity

    protected void startWithPools(boolean separateStores) {
        def params = properties.defaultTemplateParams
        def config = repose.configurationProvider
        config.applyConfigs('common', params)
        params.targetPort = startOrigin(separateStores)
        config.applyConfigs('features/services/httpconnectionpool/clientauth/common', params)
        def scenario = separateStores ? 'multistore' : 'singlestore'
        config.applyConfigs("features/services/httpconnectionpool/clientauth/$scenario", params)

        identity = new MockIdentityV2Service(params.identityPort, params.targetPort)
        deproxy = new Deproxy()
        deproxy.addEndpoint(params.identityPort, 'identity service', null, identity.handler)
        repose.start()
    }

    private int startOrigin(boolean separateStores) {
        server = new Server()
        def tls = new SslContextFactory.Server()
        tls.keyStorePath = new File(repose.configDir, separateStores ? 'server.jks' : 'single.jks').absolutePath
        tls.keyStorePassword = 'password'
        tls.keyManagerPassword = 'password'
        tls.needClientAuth = true
        if (separateStores) {
            tls.trustStorePath = new File(repose.configDir, 'client.jks').absolutePath
            tls.trustStorePassword = 'password'
        }
        def http = new HttpConfiguration()
        http.addCustomizer(new SecureRequestCustomizer())
        def connector = new ServerConnector(server,
            new SslConnectionFactory(tls, HttpVersion.HTTP_1_1.asString()), new HttpConnectionFactory(http))
        connector.port = 0
        server.addConnector(connector)
        server.handler = new Handler.Abstract() {
            @Override
            boolean handle(Request request, Response response, Callback callback) {
                if (request.headers.get('x-tenant-id') == identity.client_tenantid &&
                    request.headers.get('x-tenant-name') == identity.client_tenantname) {
                    response.status = HttpServletResponse.SC_OK
                    response.headers.put('Content-Type', CONTENT_TYPE)
                    response.write(true, ByteBuffer.wrap(RESPONSE), callback)
                } else {
                    response.status = HttpServletResponse.SC_UNAUTHORIZED
                    callback.succeeded()
                }
                true
            }
        }
        server.start()
        connector.localPort
    }

    def cleanupSpec() {
        server?.stop()
    }

    def "authenticate the caller and forward tenant headers through a pool with a client certificate"() {
        given:
        identity.client_token = UUID.randomUUID().toString()
        identity.client_tenantid = 'mytenant'
        identity.client_tenantname = 'mytenantname'
        def request = new HttpGet(reposeEndpoint)
        request.addHeader('X-Auth-Token', identity.client_token)

        when:
        def client = HttpClients.createDefault()
        def response = client.execute(request)

        then:
        response.statusLine.statusCode == HttpServletResponse.SC_OK
        response.entity.contentType.value == CONTENT_TYPE
        Arrays.equals(response.entity.content.bytes, RESPONSE)

        cleanup:
        response?.close()
        client?.close()
    }
}
