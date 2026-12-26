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

const createOrigin = require('./origin');

const atomEntry = '<?xml version="1.0" encoding="UTF-8"?>' +
    '<atom:entry xmlns:atom="http://www.w3.org/2005/Atom" xmlns="http://docs.rackspace.com/core/event" xmlns:cb-bin="http://docs.rackspace.com/usage/cloudbackup/bandwidthIn">' +
    '<atom:id>urn:uuid:8d89673c-c989-11e1-895a-0b3d632a8a89</atom:id>' +
    '<atom:category term="tid:1234" />' +
    '<atom:category term="rgn:DFW" />' +
    '<atom:category term="dc:DFW1" />' +
    '<atom:category term="rid:3863d42a-ec9a-11e1-8e12-df8baa3ca440" />' +
    '<atom:category term="cloudbackup.bandwidthIn.agent.usage" />' +
    '<atom:category term="type:cloudbackup.bandwidthIn.agent.usage" />' +
    '<atom:content type="application/xml">' +
    '<event dataCenter="DFW1" endTime="2012-06-15T10:19:52Z" environment="PROD" id="8d89673c-c989-11e1-895a-0b3d632a8a89" region="DFW" resourceId="3863d42a-ec9a-11e1-8e12-df8baa3ca440" startTime="2012-06-14T10:19:52Z" tenantId="1234" type="USAGE" version="1">' +
    '<cb-bin:product bandwidthIn="192998" resourceType="AGENT" serverID="944576fa-ec99-11e1-bb8e-ebb21b47fa86" serviceCode="CloudBackup" version="1" />' +
    '</event>' +
    '</atom:content>' +
    '<atom:link href="https://ord.feeds.api.rackspacecloud.com/backup/events/entries/urn:uuid:8d89673c-c989-11e1-895a-0b3d632a8a89" rel="self" />' +
    '<atom:updated>2013-02-28T19:28:57.758Z</atom:updated>' +
    '<atom:published>2013-02-28T19:28:57.758Z</atom:published>' +
    '</atom:entry>';

createOrigin(atomEntry).listen(8080);
