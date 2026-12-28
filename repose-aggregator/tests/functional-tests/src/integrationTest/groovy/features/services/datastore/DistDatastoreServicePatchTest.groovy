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
package features.services.datastore

import org.openrepose.core.services.datastore.types.StringValue
import spock.lang.Tag

@Tag("scaffold.category.Services")
class DistDatastoreServicePatchTest extends DistDatastoreWriteSpec {
    String getWriteMethod() { 'PATCH' }

    String getSuccessCode() { '200' }

    byte[] encode(String value) { serializer.writeObject(new StringValue.Patch(value)) }

    String decode(byte[] body) { serializer.readObject(body).value }

    def "PATCH requires a patch object"() {
        expect:
        request('PATCH', key, serializer.writeObject('test data')).code == '400'
    }

    def "PATCH appends to the previous value"() {
        expect:
        write('test data').code == '200'
        write('MY NEW VALUE').code == '200'
        readValue() == 'test dataMY NEW VALUE'
    }
}
