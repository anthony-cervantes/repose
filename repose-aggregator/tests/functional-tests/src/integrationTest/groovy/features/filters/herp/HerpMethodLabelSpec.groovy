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
package features.filters.herp

import org.rackspace.deproxy.Deproxy
import spock.lang.Shared

abstract class HerpMethodLabelSpec extends HerpLogSpec {
    @Shared private boolean maskForbidden

    protected void startValidator(boolean masked) {
        maskForbidden = masked
        def params = properties.defaultTemplateParams
        def config = repose.configurationProvider
        config.applyConfigs('common', params)
        config.applyConfigs('features/filters/herp', params)
        config.applyConfigs('features/filters/herp/apivalidatorstatemachine' + (masked ? 'masked' : ''), params)
        deproxy = new Deproxy()
        deproxy.addEndpoint(properties.targetPort)
        repose.start()
    }

    def "log the method label for #method with roles #roles"() {
        given:
        reposeLogSearch.cleanLog()

        when:
        def chain = deproxy.makeRequest(url: reposeEndpoint + '/resources', method: method,
            headers: roles ? ['x-roles': roles] : [:])
        def record = readRecord()

        then:
        chain.handlings.size() == 1
        record.MethodLabel == (maskForbidden && !allowed ? '' : label)
        record.Request.Method == method

        where:
        method   | roles                         | allowed | label
        'GET'    | 'raxRolesEnabled, a:observer' | true    | 'Get Test'
        'GET'    | 'raxRolesEnabled'             | false   | 'Get Test'
        'POST'   | 'raxRolesEnabled, a:admin'    | true    | 'Create Test'
        'POST'   | null                          | false   | 'Create Test'
        'DELETE' | null                          | true    | 'Delete Test'
    }
}
