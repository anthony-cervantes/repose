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

import features.TlsClientSpec
import org.apache.http.client.methods.HttpPut
import org.apache.http.entity.ByteArrayEntity
import org.openrepose.commons.utils.io.ObjectSerializer
import org.openrepose.core.services.datastore.types.StringValue
import org.openrepose.framework.test.PortFinder

abstract class DatastoreClientAuthSpec extends TlsClientSpec {
    protected int putValue(String scenario, String keys, String trust) {
        def port = PortFinder.instance.getNextOpenPort()
        def params = properties.defaultTemplateParams + [datastorePort: port]
        def config = repose.configurationProvider
        config.applyConfigs('common', params)
        config.applyConfigs('features/services/datastore/clientauth', params)
        config.applyConfigs("features/services/datastore/clientauth/$scenario", params)
        repose.start()

        def request = new HttpPut("https://localhost:$port/powerapi/dist-datastore/objects/${UUID.randomUUID()}")
        def serializer = new ObjectSerializer(getClass().classLoader)
        request.entity = new ByteArrayEntity(serializer.writeObject(new StringValue('test data')))
        request.setHeader('X-TTL', '5')
        send(request, keys, trust)
    }
}
