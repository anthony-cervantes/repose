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

const serviceCatalog = [{
    endpoints: ['ORD', 'DFW'].map(region => ({
        internalURL: 'https://snet-storage.stg.swift.racklabs.com/v1/US_1234567',
        publicURL: 'https://storage.stg.swift.racklabs.com/v1/US_1234567',
        region,
        tenantId: 'US_1234567'
    })),
    name: 'cloudFiles',
    type: 'object-store'
}, {
    endpoints: [{
        internalURL: 'https://service-internal.com/v1/1234567',
        publicURL: 'https://service-public.com/v1/1234567',
        region: 'DFW',
        tenantId: '1234567'
    }],
    name: 'testEndpoint123456',
    type: 'MOSSO'
}];

function access({ tokenId, expires, tenantId, userId, userName, storageId = tenantId, extraRoles = [] }) {
    const description = 'A Role that allows a user access to keystone Service methods';
    return {
        serviceCatalog,
        token: {
            'RAX-AUTH:authenticatedBy': ['PASSWORD'],
            expires,
            id: tokenId,
            tenant: { id: tenantId, name: tenantId }
        },
        user: {
            'RAX-AUTH:defaultRegion': 'ORD',
            id: userId,
            name: userName,
            roles: [
                { description, id: '5', name: 'object-store:default', tenantId: storageId },
                { description, id: '684', name: 'compute:default', tenantId },
                ...extraRoles,
                { description: 'User Admin Role.', id: '3', name: 'identity:user-admin' }
            ]
        }
    };
}

const admin = access({
    tokenId: 'legit-token',
    expires: '2016-01-27T03:58:00.670Z',
    tenantId: '1234567',
    userId: '24b5848caea44c31890d5a2018247342',
    userName: 'complex:admin',
    storageId: 'US_1234567'
});
const extraRoles = [
    { description: 'Bogus User Role 1.', id: '101', name: 'bogus:user-101', tenantId: 'BOGUS_101' },
    { description: 'Bogus User Role 2.', id: '102', name: 'bogus:user-102', tenantId: 'BOGUS_102' },
    { description: 'Bogus User Role 3.', id: '102', name: 'bogus:user-103', tenantId: 'BOGUS_103' }
];

app.post('/v2.0/tokens', (req, res) => res.json({ access: admin }));

app.get('/v2.0/tokens/:token_id', (req, res) => {
    const token = req.params.token_id;
    const userId = token.slice(0, 10);
    const expires = new Date(Date.now() + 86_400_000).toISOString().replace(/\.\d{3}Z$/, 'Z');
    res.json({ access: access({ tokenId: token, expires, tenantId: userId, userId, userName: 'username', extraRoles }) });
});

app.get('/v2.0/users/:user_id/RAX-KSGRP', (req, res) => {
    res.json({
        'RAX-KSGRP:groups': [{ id: '0', name: 'Default', description: 'Default Limits' }],
        'RAX-KSGRP:groups_links': []
    });
});

app.get('/', (req, res) => res.send('hello world'));
app.listen(9090);
