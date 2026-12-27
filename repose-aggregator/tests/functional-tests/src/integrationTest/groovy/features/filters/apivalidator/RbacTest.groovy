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
package features.filters.apivalidator

import spock.lang.Tag
import org.openrepose.framework.test.ReposeValveTest
import org.rackspace.deproxy.Deproxy

@Tag("scaffold.category.XmlParsing")
class RbacTest extends ReposeValveTest {

    private static final List<String> COLLECTIONS = ['/widgets', '/gizmos', '/widgets/1234/gizmos']
    private static final List<String> ITEMS = ['/widgets/1234', '/gizmos/5678', '/widgets/1234/gizmos/5678']
    private static final List<String> ROLE_HEADERS = [
        ['cwaas:observer', ''], ['cwaas:creator', ''], ['cwaas:admin', '']
    ].combinations().collect { it.findAll().join(',') }

    def setupSpec() {
        deproxy = new Deproxy()
        deproxy.addEndpoint(properties.targetPort)

        def params = properties.getDefaultTemplateParams()
        repose.configurationProvider.applyConfigs("common", params)
        repose.configurationProvider.applyConfigs("features/filters/apivalidator/rbac", params)
        repose.start()

        repose.waitForNon500FromUrl(reposeEndpoint + "/")
    }

    def "#method #path with roles [#roles] returns #expected"() {
        when:
        def chain = deproxy.makeRequest(url: reposeEndpoint + path, method: method, headers: ['X-Roles': roles])

        then:
        chain.receivedResponse.code == expected
        chain.handlings.size() == (allowed ? 1 : 0)

        where:
        [path, method, roles] << [COLLECTIONS + ITEMS, ['GET', 'POST', 'PUT', 'DELETE'], ROLE_HEADERS].combinations()
        admin = roles.contains('cwaas:admin')
        writer = admin || roles.contains('cwaas:creator')
        allowed = method == 'GET' ||
            (method == 'POST' && path in COLLECTIONS && writer) ||
            (method == 'PUT' && path in ['/widgets/1234', '/gizmos/5678'] && writer) ||
            (method == 'DELETE' && path in ITEMS && admin)
        expected = allowed ? '200' : '405'
    }
}
