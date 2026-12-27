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
package features.filters.apivalidator.absolutePaths

import features.filters.apivalidator.WadlPathSpec
import spock.lang.Tag
import spock.lang.TempDir

import java.nio.file.Files
import java.util.regex.Pattern

@Tag("scaffold.category.XmlParsing")
class ValdiatorAbsoluteWadlPathTest extends WadlPathSpec {
    @TempDir
    File directory
    File wadl

    def setup() {
        applyValidatorConfigs('wadlpath/good')
        wadl = new File(directory, 'external api #1.wadl')
        new File(configDirectory, 'validator.cfg.xml').text = """
            <validators multi-role-match="true" xmlns="http://docs.openrepose.org/repose/validator/v1.0">
                <validator role="test_user" wadl="${wadl.absolutePath}" default="false"/>
            </validators>
        """
    }

    private void installWadl() {
        Files.move(new File(configDirectory, 'generic_pass.wadl').toPath(), wadl.toPath())
    }

    def "loads an absolute WADL outside the configuration directory"() {
        given:
        installWadl()

        expect:
        checkWadl(wadl, '404')
    }

    def "a missing absolute WADL returns 502 and reloads when the file appears"() {
        given:
        checkWadl(wadl, '502')

        when:
        installWadl()
        reposeLogSearch.awaitByString(Pattern.quote("WADL file changed: ${wadl.toURI()}"), 1, 35)

        then:
        requestStatus('test_user') == '404'
        reposeLogSearch.searchByString('WADL Processing Error:').size() == 1
    }
}
