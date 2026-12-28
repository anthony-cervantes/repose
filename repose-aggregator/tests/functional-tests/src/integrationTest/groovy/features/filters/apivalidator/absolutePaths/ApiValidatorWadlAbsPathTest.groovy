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

import java.nio.file.Files

@Tag("scaffold.category.XmlParsing")
class ApiValidatorWadlAbsPathTest extends WadlPathSpec {
    def setup() {
        applyValidatorConfigs('wadlpath/good')
        applyValidatorConfigs('absolutepathconfig')
    }

    def "loads the relative WADL for the default validator"() {
        given:
        applyValidatorConfigs('absolutepathconfig/relatedconfig')

        expect:
        checkWadl(new File(configDirectory, 'generic_pass.wadl'), '404')
    }

    def "loads the absolute WADL from the configured subdirectory"() {
        given:
        def wadl = new File(configDirectory, 'relatedconfig/generic_pass.wadl')
        Files.move(new File(configDirectory, 'generic_pass.wadl').toPath(), wadl.toPath())

        expect:
        checkWadl(wadl, '404')
    }
}
