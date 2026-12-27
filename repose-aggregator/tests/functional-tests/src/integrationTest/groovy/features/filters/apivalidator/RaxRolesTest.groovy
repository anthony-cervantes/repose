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

@Tag("scaffold.category.XmlParsing")
class RaxRolesTest extends RaxRolesSpec {
    @Override
    protected boolean isMaskingForbidden() { false }

    def "#method with spaces or dashes in role names (#roles)"() {
        expect:
        status(method, '/a', ['x-roles': roles]) == expected

        where:
        method   | roles                                   | expected
        "GET"    | "role-with-dashes, This-Is-A-Role"      | "200"
        "GET"    | "role-with-dashes, This,Is,A,Role"      | "403"
        "GET"    | "role-with-spaces, a:admin wsp"         | "200"
        "GET"    | "role-with-spaces, This Is A Role"      | "200"
        "GET"    | "role-with-spaces, This,Is,A,Role"      | "403"
        "GET"    | "role-with-spaces, This Is A&#xA0;Role" | "403"
        "GET"    | "role-with-spaces, a:admin"             | "403"
        "POST"   | "role-with-dashes, This-Is-A-Role"      | "403"
        "POST"   | "role-with-spaces, This Is A Role"      | "403"
        "POST"   | "role-with-spaces, a:admin wsp"         | "200"
        "POST"   | "role-with-spaces, a:admin, wsp"        | "403"
        "DELETE" | "role-with-dashes, This-Is-A-Role"      | "403"
        "DELETE" | "role-with-spaces, This Is A Role"      | "403"
        "DELETE" | "role-with-spaces, a:admin wsp"         | "200"
        "PUT"    | "role-with-dashes, This-Is-A-Role"      | "405"
        "PUT"    | "role-with-spaces, This Is A Role"      | "405"
        "PUT"    | "role-with-spaces, a:admin wsp"         | "405"
    }
}
