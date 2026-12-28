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

function copyHeaders(req, res) {
    // Preserve duplicate headers by numbering each header in arrival order.
    const headers = req.rawHeaders;
    for (let i = 0; i < headers.length; i += 2) {
        const index = String(i / 2).padStart(3, '0').slice(-3);
        res.set(`ReqHdr-${index}-${headers[i]}`, headers[i + 1]);
    }
}

function reply(status, body, atom = false) {
    return (req, res) => {
        if (atom) {
            res.set('content-type', 'application/atom+xml');
            res.set('x-pp-user', 'user1');
        }
        if (req.header('Copy-Req-Hdr-To-Res')?.trim().toLowerCase().startsWith('t')) {
            copyHeaders(req, res);
        }
        const override = req.header('Mock-Origin-Res-Status');
        res.status(override ? Number.parseInt(override, 10) : status).send(body);
    };
}

module.exports = function createOrigin(atomEntry) {
    const app = express();
    app.disable('etag');
    app.use((req, res, next) => {
        // Wait for uploads to finish without retaining their bodies in memory.
        req.once('end', next);
        req.resume();
    });

    app.route('/{*splat}')
        .get(reply(200, '{"server":"obtained successfully"}'))
        .put(reply(201, '{"server":"updated successfully"}', true))
        .delete(reply(204, '{"server":"deleted successfully"}'))
        .post(reply(201, atomEntry || '{"server":"added successfully"}', Boolean(atomEntry)));
    return app;
};
