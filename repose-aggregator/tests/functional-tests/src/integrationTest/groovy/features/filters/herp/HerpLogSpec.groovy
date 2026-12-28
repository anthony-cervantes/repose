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

import groovy.json.JsonSlurper
import org.openrepose.framework.test.ReposeValveTest

abstract class HerpLogSpec extends ReposeValveTest {
    protected Map readRecord() {
        String line = reposeLogSearch.awaitByString('INFO  highly-efficient-record-processor-post-Logger').last()
        def record = new JsonSlurper().parseText(line.substring(line.indexOf('{')))
        assert record.keySet().containsAll(['GUID', 'ServiceCode', 'Region', 'DataCenter', 'Timestamp', 'MethodLabel'])
        assert record.Request.keySet().containsAll(['Method', 'URL', 'Parameters', 'UserName', 'ImpersonatorName',
                                                   'ProjectID', 'Roles', 'UserAgent'])
        assert record.Response.keySet().containsAll(['Code', 'Message'])
        record
    }
}
