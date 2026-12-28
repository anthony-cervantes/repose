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

import org.openrepose.framework.test.ReposeValveTest
import org.rackspace.deproxy.Deproxy

abstract class RaxRolesSpec extends ReposeValveTest {
    protected abstract boolean isMaskingForbidden()

    def setupSpec() {
        deproxy = new Deproxy()
        deproxy.addEndpoint(properties.targetPort)
        def params = properties.defaultTemplateParams
        String config = 'features/filters/apivalidator/raxroles'
        repose.configurationProvider.applyConfigs('common', params)
        repose.configurationProvider.applyConfigs('features/filters/apivalidator/common', params)
        repose.configurationProvider.applyConfigs(isMaskingForbidden() ? "$config/maskraxroles403" : config, params)
        repose.start()
        repose.waitForNon500FromUrl(reposeEndpoint)
    }

    protected String status(String method, String path, Map headers) {
        deproxy.makeRequest(url: reposeEndpoint + path, method: method, headers: headers).receivedResponse.code
    }

    def "#method #path with roles #roles"() {
        expect:
        status(method, path, roles == null ? null : ['x-roles': roles]) == (isMaskingForbidden() ? masked : unmasked)

        where:
        method   | path    | roles                                  | unmasked | masked

        // Role checks disabled
        "GET"    | "/a"    | "raxRolesDisabled, allroles"           | "200"    | "200"
        "GET"    | "/a"    | "raxRolesDisabled, a:observer"         | "200"    | "200"
        "GET"    | "/a"    | "raxRolesDisabled"                     | "200"    | "200"
        "PUT"    | "/a"    | "raxRolesDisabled"                     | "200"    | "200"
        "POST"   | "/a"    | "raxRolesDisabled"                     | "200"    | "200"
        "DELETE" | "/a"    | "raxRolesDisabled"                     | "200"    | "200"
        "PATCH"  | "/a"    | "raxRolesDisabled"                     | "405"    | "405"

        // Roles on methods
        "GET"    | "/a"    | "raxRolesEnabled, a:observer"          | "200"    | "200"
        "GET"    | "/a"    | "raxRolesEnabled, a:observer, a:bar"   | "200"    | "200"
        "GET"    | "/a"    | "raxRolesEnabled, a:bar, a:admin"      | "200"    | "200"
        "GET"    | "/a"    | "raxRolesEnabled, a:admin"             | "200"    | "200"
        "GET"    | "/a"    | "raxRolesEnabled"                      | "403"    | "404"
        "GET"    | "/a"    | "raxRolesEnabled, a:creator"           | "403"    | "404"
        "GET"    | "/a"    | null                                   | "403"    | "403"
        "POST"   | "/a"    | "raxRolesEnabled, a:admin"             | "200"    | "200"
        "POST"   | "/a"    | "raxRolesEnabled, a:bar, a:admin"      | "200"    | "200"
        "POST"   | "/a"    | "raxRolesEnabled"                      | "403"    | "404"
        "POST"   | "/a"    | "raxRolesEnabled, a:observer"          | "403"    | "405"
        "POST"   | "/a"    | "raxRolesEnabled, a:bar"               | "403"    | "404"
        "POST"   | "/a"    | "raxRolesEnabled, a:bar, a:observer"   | "403"    | "405"
        "POST"   | "/a"    | "raxRolesEnabled, a:creator"           | "403"    | "404"
        "POST"   | "/a"    | null                                   | "403"    | "403"
        "DELETE" | "/a"    | "raxRolesEnabled, a:admin"             | "200"    | "200"
        "DELETE" | "/a"    | "raxRolesEnabled, a:admin, a:bar"      | "200"    | "200"
        "DELETE" | "/a"    | "raxRolesEnabled, a:bar, a:admin"      | "200"    | "200"
        "DELETE" | "/a"    | "raxRolesEnabled, a:observer, a:admin" | "200"    | "200"
        "DELETE" | "/a"    | "raxRolesEnabled"                      | "403"    | "404"
        "DELETE" | "/a"    | "raxRolesEnabled, a:bar"               | "403"    | "404"
        "DELETE" | "/a"    | "raxRolesEnabled, a:bar, a:jawsome"    | "403"    | "404"
        "DELETE" | "/a"    | "raxRolesEnabled, observer, creator"   | "403"    | "404"
        "DELETE" | "/a"    | null                                   | "403"    | "403"
        "PUT"    | "/a"    | "raxRolesEnabled"                      | "405"    | "404"
        "PUT"    | "/a"    | "raxRolesEnabled, a:admin"             | "405"    | "405"
        "PUT"    | "/a"    | "raxRolesEnabled, a:bar"               | "405"    | "404"
        "PUT"    | "/a"    | "raxRolesEnabled, a:observer, a:bar"   | "405"    | "405"
        "PUT"    | "/a"    | "raxRolesEnabled, a:bar, a:jawsome"    | "405"    | "404"

        // Roles on resources
        "GET"    | "/a"    | "test_user3, a:admin"                  | "200"    | "200"
        "GET"    | "/a"    | "test_user3, a:observer"               | "200"    | "200"
        "GET"    | "/a"    | "test_user3"                           | "403"    | "404"
        "GET"    | "/a"    | "test_user3, b:creator"                | "403"    | "404"
        "PUT"    | "/a"    | "test_user3, a:admin"                  | "200"    | "200"
        "PUT"    | "/a"    | "test_user3, a:creator"                | "200"    | "200"
        "PUT"    | "/a"    | "test_user3, a:observer, a:admin"      | "200"    | "200"
        "PUT"    | "/a"    | "test_user3, a:bar"                    | "403"    | "404"
        "PUT"    | "/a"    | "test_user3"                           | "403"    | "404"
        "PUT"    | "/a"    | "test_user3, a:observe"                | "403"    | "404"
        "POST"   | "/a"    | "test_user3, a:admin"                  | "200"    | "200"
        "POST"   | "/a"    | "test_user3"                           | "403"    | "404"
        "POST"   | "/a"    | "test_user3, a:observer"               | "403"    | "405"
        "DELETE" | "/a"    | "test_user3, a:admin"                  | "200"    | "200"
        "DELETE" | "/a"    | "test_user3, a:creator"                | "200"    | "200"
        "DELETE" | "/a"    | "test_user3, a:observer, a:admin"      | "200"    | "200"
        "DELETE" | "/a"    | "test_user3, a:bar, a:creator"         | "200"    | "200"
        "DELETE" | "/a"    | "test_user3"                           | "403"    | "404"
        "DELETE" | "/a"    | "test_user3, a:bar"                    | "403"    | "404"
        "DELETE" | "/a"    | "test_user3, a:observe"                | "403"    | "404"
        "PUT"    | "/a"    | null                                   | "403"    | "403"

        // Roles inherited from parent resources
        "GET"    | "/a"    | "test_user4, a:admin"                  | "200"    | "200"
        "GET"    | "/a"    | "test_user4, a:observer"               | "200"    | "200"
        "GET"    | "/a"    | "test_user4, a:observer, a:bar"        | "200"    | "200"
        "GET"    | "/a"    | "test_user4, a:bar, a:admin"           | "200"    | "200"
        "GET"    | "/a"    | "test_user4, a:bar"                    | "403"    | "404"
        "GET"    | "/a"    | "test_user4, a:creator"                | "403"    | "405"
        "GET"    | "/a"    | "test_user4"                           | "403"    | "404"
        "GET"    | "/a/b"  | "test_user4, a:admin"                  | "200"    | "200"
        "GET"    | "/a/b"  | "test_user4, b:observer"               | "200"    | "200"
        "GET"    | "/a/b"  | "test_user4, b:creator"                | "403"    | "405"
        "GET"    | "/b"    | "test_user4, a:admin"                  | "404"    | "404"
        "GET"    | "/a/b"  | "test_user4, a:observer"               | "403"    | "404"
        "POST"   | "/a"    | "test_user4, a:admin"                  | "200"    | "200"
        "POST"   | "/a"    | "test_user4, a:creator"                | "200"    | "200"
        "POST"   | "/a"    | "test_user4, a:foo, a:creator"         | "200"    | "200"
        "POST"   | "/a"    | "test_user4, a:foo, a:admin"           | "200"    | "200"
        "POST"   | "/a"    | "test_user4, a:foo, b:creator"         | "403"    | "405"
        "POST"   | "/a/b"  | "test_user4, a:admin"                  | "405"    | "405"
        "POST"   | "/a/b"  | "test_user4, a:creator"                | "405"    | "405"
        "POST"   | "/a/c"  | "test_user4, a:creator"                | "404"    | "404"
        "POST"   | "/x"    | "test_user4, a:admin"                  | "404"    | "404"
        "POST"   | "/b"    | "test_user4, a:creator"                | "404"    | "404"
        "POST"   | "/a"    | "test_user4, b:creator"                | "403"    | "405"
        "POST"   | "/a"    | "test_user4, a:observer"               | "403"    | "405"
        "POST"   | "/a"    | "test_user4"                           | "403"    | "404"
        "PUT"    | "/a"    | "test_user4, a:admin"                  | "405"    | "405"
        "PUT"    | "/a"    | "test_user4"                           | "405"    | "404"
        "PUT"    | "/a/b"  | "test_user4, a:admin"                  | "200"    | "200"
        "PUT"    | "/a/b"  | "test_user4, a:admin, b:observer"      | "200"    | "200"
        "PUT"    | "/a/b"  | "test_user4, a:creator"                | "200"    | "200"
        "PUT"    | "/a/b"  | "test_user4, b:creator"                | "200"    | "200"
        "PUT"    | "/a/b"  | "test_user4, b:observer, a:admin"      | "200"    | "200"
        "PUT"    | "/a/b"  | "test_user4, b:observer"               | "403"    | "405"
        "PUT"    | "/a/b"  | "test_user4"                           | "403"    | "404"
        "PUT"    | "/a/c"  | "test_user4, b:creator"                | "404"    | "404"
        "PUT"    | "/b"    | "test_user4, b:creator"                | "404"    | "404"
        "DELETE" | "/a"    | "test_user4, a:admin"                  | "405"    | "405"
        "DELETE" | "/b"    | "test_user4, a:admin"                  | "404"    | "404"
        "DELETE" | "/a/b"  | "test_user4, a:admin"                  | "200"    | "200"
        "DELETE" | "/a/b"  | "test_user4, b:creator"                | "200"    | "200"
        "DELETE" | "/a/b"  | "test_user4, b:admin"                  | "200"    | "200"
        "DELETE" | "/a/b"  | "test_user4, b:observer"               | "403"    | "405"
        "DELETE" | "/a/b"  | "test_user4, a:creator"                | "200"    | "200"
        "DELETE" | "/a/b"  | null                                   | "403"    | "403"
        "DELETE" | "/a/c"  | "test_user4, b:creator"                | "404"    | "404"

        // Access granted to all roles
        "GET"    | "/a"    | "test_user5, a:observer"               | "200"    | "200"
        "GET"    | "/a"    | "test_user5, a:observer, a:bar"        | "200"    | "200"
        "GET"    | "/a"    | "test_user5, a:bar"                    | "200"    | "200"
        "GET"    | "/a"    | "test_user5, a:abar, a:admin"          | "200"    | "200"
        "GET"    | "/a"    | "test_user5, a:admin"                  | "200"    | "200"
        "GET"    | "/a"    | "test_user5"                           | "200"    | "200"
        "GET"    | "/a/aa" | "test_user5"                           | "200"    | "200"
        "GET"    | "/a/aa" | "test_user5, a:foo"                    | "200"    | "200"
        "POST"   | "/a"    | "test_user5, a:admin"                  | "200"    | "200"
        "POST"   | "/a"    | "test_user5, a:creator"                | "200"    | "200"
        "POST"   | "/a"    | "test_user5, a:observer"               | "403"    | "405"
        "PUT"    | "/a"    | "test_user5, a:admin"                  | "405"    | "405"
        "PUT"    | "/a/aa" | "test_user5, a:bar, a:admin"           | "200"    | "200"
        "PUT"    | "/a/aa" | "test_user5, a:bar"                    | "403"    | "405"
        "PUT"    | "/a/aa" | "test_user5"                           | "403"    | "405"
        "DELETE" | "/a"    | "test_user5, a:admin"                  | "405"    | "405"
        "DELETE" | "/a/aa" | "test_user5, a:admin"                  | "200"    | "200"
        "DELETE" | "/a/aa" | "test_user5, a:foo"                    | "403"    | "405"
        "DELETE" | "/a/aa" | "test_user5, a:creator"                | "403"    | "405"
        "DELETE" | "/a/aa" | "test_user5"                           | "403"    | "405"
        "GET"    | "/b"    | "test_user5, a:admin"                  | "200"    | "200"
        "GET"    | "/b"    | "test_user5"                           | "200"    | "200"
        "GET"    | "/b"    | "test_user5, bar"                      | "200"    | "200"
        "GET"    | "/b/c"  | "test_user5, c:admin"                  | "200"    | "200"
        "GET"    | "/b/c"  | "test_user5, c:observer"               | "200"    | "200"
        "GET"    | "/b/c"  | "test_user5, bar"                      | "200"    | "200"
        "GET"    | "/b/c"  | "test_user5"                           | "200"    | "200"
        "POST"   | "/b"    | "test_user5, b:creator"                | "200"    | "200"
        "POST"   | "/b"    | "test_user5, a:admin"                  | "200"    | "200"
        "POST"   | "/b"    | "test_user5"                           | "200"    | "200"
        "POST"   | "/b/c"  | "test_user5, c:admin"                  | "405"    | "405"
        "POST"   | "/b/c"  | "test_user5"                           | "405"    | "405"
        "DELETE" | "/b"    | "test_user5"                           | "405"    | "405"
        "DELETE" | "/b"    | "test_user5, b:admin"                  | "405"    | "405"
        "DELETE" | "/b/c"  | "test_user5"                           | "200"    | "200"
        "DELETE" | "/b/c"  | "test_user5, c:admin"                  | "200"    | "200"
        "DELETE" | "/b/c"  | "test_user5, c:creator"                | "200"    | "200"
        "DELETE" | "/a/c"  | "test_user5, c:creator"                | "404"    | "404"

        // Role checks disabled with header validation
        "POST"   | "/a"    | "test_user7, a:noone"                  | "200"    | "200"
        "POST"   | "/a"    | "test_user7, a:creator"                | "200"    | "200"
        "POST"   | "/a"    | "test_user7"                           | "200"    | "200"
        "POST"   | "/a/b"  | "test_user7"                           | "405"    | "405"
        "PUT"    | "/a"    | "test_user7"                           | "405"    | "405"
        "DELETE" | "/a"    | "test_user7"                           | "405"    | "405"
        "GET"    | "/a"    | "test_user7"                           | "405"    | "405"
        "GET"    | "/a/b"  | "test_user7, a:noone"                  | "200"    | "200"
        "PUT"    | "/a/b"  | "test_user7, a:noone"                  | "200"    | "200"
        "PUT"    | "/a/b"  | "test_user7"                           | "200"    | "200"
        "DELETE" | "/a/b"  | "test_user7"                           | "200"    | "200"
        "PUT"    | "/a/b"  | "test_user7.1, a:creator"              | "200"    | "200"
        "PUT"    | "/a"    | "test_user7.1"                         | "200"    | "200"
        "PUT"    | "/a/b"  | "test_user7.1"                         | "200"    | "200"
        "DELETE" | "/a"    | "test_user7.1"                         | "405"    | "405"
        "DELETE" | "/a/b"  | "test_user7.1"                         | "200"    | "200"
        "GET"    | "/b"    | "test_user7.1, a:noone"                | "404"    | "404"

        // No role inheritance between siblings
        "PUT"    | "/a"    | "test_user8, a:observer, a:bar"        | "403"    | "405"
        "PUT"    | "/a"    | "test_user8"                           | "403"    | "405"
        "GET"    | "/a"    | "test_user8, a:admin"                  | "200"    | "200"
        "GET"    | "/b"    | "test_user8, a:noone"                  | "200"    | "200"
        "GET"    | "/b"    | "test_user8, a:creator"                | "200"    | "200"
        "GET"    | "/b/c"  | "test_user8"                           | "200"    | "200"
        "POST"   | "/b/c"  | "test_user8"                           | "200"    | "200"

        // Nested resources
        // For test_user9 through test_user11 the masked resource is hidden even for DELETE.
        "PUT"    | "/a"    | "test_user9, a:admin"                  | "200"    | "200"
        "PUT"    | "/a"    | "test_user9, a:observer"               | "200"    | "200"
        "PUT"    | "/a"    | "test_user9, a:admin, a:observer"      | "200"    | "200"
        "PUT"    | "/a"    | "test_user9, b:observer"               | "403"    | "405"
        "PUT"    | "/a"    | "test_user9"                           | "403"    | "404"
        "DELETE" | "/a"    | "test_user9, a:admin"                  | "405"    | "405"
        "DELETE" | "/a"    | "test_user9"                           | "405"    | "404"
        "POST"   | "/a/b"  | "test_user9, a:admin"                  | "200"    | "200"
        "POST"   | "/a/b"  | "test_user9, b:creator"                | "200"    | "200"
        "POST"   | "/a/b"  | "test_user9, a:observer"               | "403"    | "404"
        "POST"   | "/a/b"  | "test_user9"                           | "403"    | "404"
        "PUT"    | "/a/b"  | "test_user9, a:admin"                  | "200"    | "200"
        "PUT"    | "/a/b"  | "test_user9, b:creator"                | "200"    | "200"
        "PUT"    | "/a/b"  | "test_user9, b:observer, a:foo"        | "200"    | "200"
        "PUT"    | "/a/b"  | "test_user9, a:creator"                | "403"    | "404"
        "PUT"    | "/a/b"  | "test_user9"                           | "403"    | "404"
        "PUT"    | "/a/b"  | "test_user9, observer"                 | "403"    | "404"

        // Duplicate removal
        "PUT"    | "/a"    | "test_user10, a:admin"                 | "200"    | "200"
        "PUT"    | "/a"    | "test_user10, a:observer"              | "200"    | "200"
        "PUT"    | "/a"    | "test_user10, a:admin, a:observer"     | "200"    | "200"
        "PUT"    | "/a"    | "test_user10, b:observer"              | "403"    | "405"
        "PUT"    | "/a"    | "test_user10"                          | "403"    | "404"
        "DELETE" | "/a"    | "test_user10, a:admin"                 | "405"    | "405"
        "DELETE" | "/a"    | "test_user10"                          | "405"    | "404"
        "POST"   | "/a/b"  | "test_user10, a:admin"                 | "200"    | "200"
        "POST"   | "/a/b"  | "test_user10, b:creator"               | "200"    | "200"
        "POST"   | "/a/b"  | "test_user10, a:observer"              | "403"    | "404"
        "POST"   | "/a/b"  | "test_user10"                          | "403"    | "404"
        "PUT"    | "/a/b"  | "test_user10, a:admin"                 | "200"    | "200"
        "PUT"    | "/a/b"  | "test_user10, b:creator"               | "200"    | "200"
        "PUT"    | "/a/b"  | "test_user10, b:observer, a:foo"       | "200"    | "200"
        "PUT"    | "/a/b"  | "test_user10, a:creator"               | "403"    | "404"
        "PUT"    | "/a/b"  | "test_user10"                          | "403"    | "404"
        "PUT"    | "/a/b"  | "test_user10, observer"                | "403"    | "404"

        // Header checks disabled
        "PUT"    | "/a"    | "test_user11, a:admin"                 | "200"    | "200"
        "PUT"    | "/a"    | "test_user11, a:observer"              | "200"    | "200"
        "PUT"    | "/a"    | "test_user11, a:admin, a:observer"     | "200"    | "200"
        "PUT"    | "/a"    | "test_user11, b:observer"              | "403"    | "405"
        "PUT"    | "/a"    | "test_user11"                          | "403"    | "404"
        "DELETE" | "/a"    | "test_user11, a:admin"                 | "405"    | "405"
        "DELETE" | "/a"    | "test_user11"                          | "405"    | "404"
        "POST"   | "/a/b"  | "test_user11, a:admin"                 | "200"    | "200"
        "POST"   | "/a/b"  | "test_user11, b:creator"               | "200"    | "200"
        "POST"   | "/a/b"  | "test_user11, a:observer"              | "403"    | "404"
        "POST"   | "/a/b"  | "test_user11"                          | "403"    | "404"
        "PUT"    | "/a/b"  | "test_user11, a:admin"                 | "200"    | "200"
        "PUT"    | "/a/b"  | "test_user11, b:creator"               | "200"    | "200"
        "PUT"    | "/a/b"  | "test_user11, b:observer, a:foo"       | "200"    | "200"
        "PUT"    | "/a/b"  | "test_user11, a:creator"               | "403"    | "404"
        "PUT"    | "/a/b"  | "test_user11"                          | "403"    | "404"
        "PUT"    | "/a/b"  | "test_user11, observer"                | "403"    | "404"

        // Methods referenced outside the resource
        "GET"    | "/a"    | "test_user12, a:admin"                 | "200"    | "200"
        "GET"    | "/a"    | "test_user12, a:observer"              | "200"    | "200"
        "GET"    | "/a"    | "test_user12, a:foo"                   | "403"    | "404"
        "GET"    | "/b"    | "test_user12, a:admin"                 | "404"    | "404"
        "POST"   | "/a"    | "test_user12, a:admin"                 | "200"    | "200"
        "POST"   | "/a"    | "test_user12, a:creator"               | "200"    | "200"
        "POST"   | "/a"    | "test_user12"                          | "403"    | "404"
        "POST"   | "/b"    | "test_user12, a:admin"                 | "404"    | "404"
        "PUT"    | "/a"    | "test_user12, a:admin"                 | "200"    | "200"
        "PUT"    | "/a"    | "test_user12, a:creator"               | "200"    | "200"
        "PUT"    | "/a"    | "test_user12, a:foo"                   | "403"    | "404"
        "PUT"    | "/b"    | "test_user12, a:admin"                 | "404"    | "404"
        "DELETE" | "/a"    | "test_user12, a:admin"                 | "200"    | "200"
        "DELETE" | "/a"    | "test_user12, a:creator"               | "403"    | "405"
        "DELETE" | "/a"    | "test_user12"                          | "403"    | "404"
        "DELETE" | "/b"    | "test_user12, a:admin"                 | "404"    | "404"
        "PATCH"  | "/a"    | "test_user12, a:admin"                 | "200"    | "200"
        "PATCH"  | "/a"    | "test_user12, a:creator"               | "403"    | "405"
        "PATCH"  | "/a"    | "test_user12"                          | "403"    | "404"
        "PATCH"  | "/b"    | "test_user12, a:admin"                 | "404"    | "404"
        "PATCH"  | "/a"    | "test_user, a:admin"                   | "403"    | "403"
        "PUT"    | "/a"    | "test_user, a:admin"                   | "403"    | "403"
        "POST"   | "/a"    | "test_user, a:admin"                   | "403"    | "403"
        "GET"    | "/a"    | "test_user, a:admin"                   | "403"    | "403"
        "GET"    | "/v"    | "test_user12"                          | "200"    | "200"
        "GET"    | "/v"    | "test_user12, a:admin"                 | "200"    | "200"
        "GET"    | "/v"    | "test_user12, a:foo"                   | "200"    | "200"
    }
}
