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

import features.TlsClientSpec
import org.apache.http.client.methods.HttpGet
import org.rackspace.deproxy.Deproxy
import spock.lang.Shared

import javax.net.ssl.SSLException

/** Use the same test trust store for both sides of each positive/negative comparison. */
abstract class ClientAuthSpec extends TlsClientSpec {
    @Shared
    private String keys
    @Shared
    private String trust

    protected void startWithClientAuth(boolean separateStores) {
        keys = separateStores ? 'client.jks' : 'single.jks'
        trust = separateStores ? 'server.jks' : 'single.jks'
        def params = properties.defaultTemplateParams
        def config = repose.configurationProvider
        config.applyConfigs('common', params)
        config.applyConfigs('features/core/security/clientauth', params)
        if (!separateStores) config.applyConfigs('features/core/security/clientauth/singlestore', params)
        deproxy = new Deproxy()
        deproxy.addEndpoint(properties.targetPort)
        repose.start()
    }

    def "a client presenting its certificate reaches the origin"() {
        expect:
        send(new HttpGet("https://localhost:$properties.reposePort"), keys, trust) == 200
    }

    def "a client trusting the server but presenting no certificate is rejected"() {
        when:
        send(new HttpGet("https://localhost:$properties.reposePort"), null, trust)

        then:
        thrown(SSLException)
    }
}
