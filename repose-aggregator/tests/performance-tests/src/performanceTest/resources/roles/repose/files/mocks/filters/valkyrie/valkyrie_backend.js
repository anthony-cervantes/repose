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

const express = require('express');
const app = express();
app.disable('etag');

function deviceId() {
    return Math.floor(Math.random() * 900000) + 100000;
}

app.get('/account/:tenant/inventory', (req, res) => {
    const inventory = ['racker', 'racker', 'hyoog_json'].map(permission => {
        const id = deviceId();
        return {
            status: 'Online',
            datacenter: 'Datacenter (ABC1)',
            name: `${id}-hyp1.abc.rvi.local`,
            ipv6_network: '',
            type: 'Server',
            primary_ipv4: '',
            primary_ipv6: '',
            primary_ipv4_gateway: '',
            datacenter_id: 1,
            platform: 'Super Server',
            nickname: null,
            os: 'Penguin Power',
            account_number: req.params.tenant,
            primary_ipv4_netmask: '',
            id,
            ipv6_server_allocation_block: '',
            permissions: [permission]
        };
    });
    res.json({ inventory });
});

app.get('/account/:tenant/permissions/contacts/:devices/by_contact/:contact/effective', (req, res) => {
    function permission(type, typeId, name, itemId = 862323) {
        return {
            item_type_id: 2,
            permission_type_id: typeId,
            item_type_name: type,
            contact_id: req.params.contact,
            account_number: req.params.tenant,
            permission_name: name,
            item_id: itemId,
            id: 0
        };
    }

    res.json({
        contact_permissions: [
            permission('devices', 15, 'butts', deviceId()),
            permission('devices', 12, 'butts', deviceId()),
            permission('devices', 9, 'admin_product'),
            permission('devices', 2, 'edit_product'),
            permission('accounts', 9, 'upgrade_account'),
            permission('accounts', 2, 'edit_ticket'),
            permission('accounts', 6, 'view_domain'),
            permission('accounts', 17, 'view_reports'),
            permission('accounts', 10, 'manage_users'),
            permission('accounts', 7, 'edit_domain'),
            permission('accounts', 15, 'also_butts'),
            permission('devices', 7, 'hyoog_json', deviceId())
        ]
    });
});

app.listen(6060);
