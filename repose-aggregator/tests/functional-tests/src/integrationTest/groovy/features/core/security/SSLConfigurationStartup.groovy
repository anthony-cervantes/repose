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
package features.core.security

import org.apache.http.client.methods.HttpGet
import org.apache.http.conn.ssl.NoopHostnameVerifier
import org.apache.http.conn.ssl.SSLConnectionSocketFactory
import org.apache.http.conn.ssl.TrustSelfSignedStrategy
import org.apache.http.impl.client.HttpClients
import org.apache.http.ssl.SSLContexts
import spock.lang.Tag
import org.openrepose.framework.test.ReposeValveTest
import org.rackspace.deproxy.Deproxy
import spock.lang.Unroll

/**
 * Make sure we can start up with SSL configuration parameters
 */
@Tag("scaffold.category.Core")
class SSLConfigurationStartup extends ReposeValveTest {

    def setupSpec() {
        cleanLogDirectory()
        def params = properties.defaultTemplateParams
        repose.configurationProvider.cleanConfigDirectory()
        repose.configurationProvider.applyConfigs("common", params)
        repose.configurationProvider.applyConfigs("features/core/security/simplessl", params)

        repose.start()
        deproxy = new Deproxy()
        deproxy.addEndpoint(properties.targetPort)
    }

    private int request(String protocol, String cipher) {
        def context = SSLContexts.custom().loadTrustMaterial(TrustSelfSignedStrategy.INSTANCE).build()
        def factory = new SSLConnectionSocketFactory(context,
            protocol ? [protocol] as String[] : null,
            cipher ? [cipher] as String[] : null,
            NoopHostnameVerifier.INSTANCE)
        HttpClients.custom().setSSLSocketFactory(factory).build().withCloseable { client ->
            client.execute(new HttpGet("https://localhost:$properties.reposePort")).withCloseable { response ->
                response.statusLine.statusCode
            }
        }
    }

    @Unroll
    def 'Can execute a simple request via SSL using TLSv1.2 and #cipher'() {
        expect:
        request('TLSv1.2', cipher) == 200

        where:
        cipher << [
            'TLS_ECDHE_RSA_WITH_AES_128_CBC_SHA',
            'TLS_ECDHE_RSA_WITH_AES_128_CBC_SHA256',
            'TLS_ECDHE_RSA_WITH_AES_128_GCM_SHA256',
            'TLS_ECDHE_RSA_WITH_AES_256_CBC_SHA',
            'TLS_ECDHE_RSA_WITH_AES_256_CBC_SHA384',
            'TLS_ECDHE_RSA_WITH_AES_256_GCM_SHA384'
        ]
    }

    @Unroll
    def "Can't execute a simple request via SSL using #protocol and #cipher"() {
        when:
        request(protocol, cipher)

        then:
        thrown IOException

        where:
        protocol  | cipher
        'SSLv3'   | null
        'TLSv1'   | null
        'TLSv1.1' | null
        null      | 'TLS_RSA_WITH_AES_256_CBC_SHA256'
        null      | 'TLS_RSA_WITH_AES_256_GCM_SHA384'
        null      | 'TLS_ECDH_RSA_WITH_AES_256_CBC_SHA384'
        null      | 'TLS_ECDH_RSA_WITH_AES_256_GCM_SHA384'
        'SSLv3'   | 'SSL_DHE_RSA_WITH_DES_CBC_SHA'
        'TLSv1'   | 'TLS_ECDHE_RSA_WITH_AES_128_CBC_SHA'
        'TLSv1.1' | 'TLS_ECDHE_RSA_WITH_AES_128_CBC_SHA'
    }
}
