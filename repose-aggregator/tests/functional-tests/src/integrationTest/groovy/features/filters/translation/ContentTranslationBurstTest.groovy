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
package features.filters.translation

import org.openrepose.framework.test.ReposeValveTest
import org.rackspace.deproxy.Deproxy
import org.rackspace.deproxy.Response
import spock.lang.Tag

import static org.openrepose.framework.test.ReposeLauncher.MAX_STARTUP_TIME

@Tag("scaffold.category.Filters")
@Tag("scaffold.category.Intense")
class ContentTranslationBurstTest extends ReposeValveTest {
    private static final String XML = 'application/xml'

    private static String document(String user) {
        "<a><remove-me>test</remove-me>Stuff-$user</a>"
    }

    def setupSpec() {
        deproxy = new Deproxy()
        deproxy.addEndpoint(port: properties.targetPort, defaultHandler: { request ->
            def user = request.headers.getFirstValue('x-pp-user')
            new Response(200, 'OK', ['content-type': XML, 'x-pp-user': user], document(user))
        })
    }

    def "#phase translation keeps each client's headers and content under load"() {
        given:
        def params = properties.defaultTemplateParams
        reposeLogSearch.cleanLog()
        repose.configurationProvider.applyConfigs('common', params)
        repose.configurationProvider.applyConfigs('features/filters/translation/common', params)
        repose.configurationProvider.applyConfigs("features/filters/translation/missingContent/$phase", params)
        repose.start()
        assert reposeLogSearch.awaitByString(' -- Repose ready', 1, MAX_STARTUP_TIME)

        when:
        def statuses = runClients(100) { client ->
            (1..50).collect { call ->
                String user = "user-$client-$call"
                def headers = ['accept': XML, 'x-pp-user': user, 'x-tenant-name': 'tenant1']
                def args = [url: reposeEndpoint, method: method, headers: headers]
                if (phase == 'request') {
                    headers['content-type'] = XML
                    args.requestBody = document(user)
                }

                def chain = deproxy.makeRequest(args)
                assert chain.handlings.size() == 1
                def forwarded = chain.handlings.first().request
                assert forwarded.headers.getFirstValue('x-tenant-name') == 'tenant1'
                assert forwarded.headers.getFirstValue('accept') == XML
                assert forwarded.headers.getFirstValue('x-pp-user') == user
                def translated = phase == 'request' ? forwarded : chain.receivedResponse
                assert chain.receivedResponse.headers.getFirstValue('x-pp-user') == user
                assert translated.body == "<a>Stuff-$user</a>"
                chain.receivedResponse.code
            }
        }

        then:
        statuses.flatten().countBy { it } == ['200': 5000]

        cleanup:
        repose.stop()

        where:
        phase      | method
        'request'  | 'POST'
        'response' | 'PUT'
    }
}
