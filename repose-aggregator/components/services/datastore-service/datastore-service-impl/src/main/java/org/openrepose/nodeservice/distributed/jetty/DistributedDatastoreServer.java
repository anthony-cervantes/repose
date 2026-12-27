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
package org.openrepose.nodeservice.distributed.jetty;

import org.eclipse.jetty.server.HttpConnectionFactory;
import org.eclipse.jetty.server.Server;
import org.eclipse.jetty.server.ServerConnector;
import org.eclipse.jetty.ee11.servlet.ServletContextHandler;
import org.eclipse.jetty.ee11.servlet.ServletHolder;
import org.eclipse.jetty.util.ssl.SslContextFactory;
import org.openrepose.commons.utils.io.FileUtilities;
import org.openrepose.core.services.datastore.distributed.config.DistributedDatastoreConfiguration;
import org.openrepose.nodeservice.distributed.servlet.DistributedDatastoreServlet;

public class DistributedDatastoreServer {

    private final String nodeId;
    private final DistributedDatastoreServlet ddServlet;
    private final DistributedDatastoreConfiguration ddConfig;

    private int port;
    private Server server;

    public DistributedDatastoreServer(String nodeId,
                                      DistributedDatastoreServlet ddServlet,
                                      DistributedDatastoreConfiguration ddConfig
    ) {
        this.nodeId = nodeId;
        this.ddServlet = ddServlet;
        this.ddConfig = ddConfig;
    }

    /** Start or move the listener. Only a successfully bound port may be reused. */
    public synchronized void runServer(int port, String configRoot) throws Exception {
        if (server != null && server.isStarted() && this.port == port) {
            return;
        }

        stop();
        Server candidate = new Server();
        ServerConnector connector = createConnector(candidate, configRoot);
        connector.getConnectionFactory(HttpConnectionFactory.class).getHttpConfiguration().setSendServerVersion(false);
        connector.setPort(port);
        candidate.addConnector(connector);

        ServletContextHandler context = new ServletContextHandler();
        context.setContextPath("/");
        ServletHolder holder = new ServletHolder(ddServlet);
        holder.setName("DistDatastoreServlet-" + nodeId);
        context.addServlet(holder, "/*");
        candidate.setHandler(context);
        candidate.setStopAtShutdown(true);

        try {
            candidate.start();
        } catch (Exception failure) {
            try {
                candidate.stop();
            } catch (Exception cleanupFailure) {
                failure.addSuppressed(cleanupFailure);
            }
            throw failure;
        }
        server = candidate;
        this.port = port;
    }

    private ServerConnector createConnector(Server candidate, String configRoot) {
        if (ddConfig.getKeystoreFilename() == null) {
            return new ServerConnector(candidate);
        }

        SslContextFactory.Server tls = new SslContextFactory.Server();
        tls.setKeyStorePath(FileUtilities.guardedAbsoluteFile(configRoot, ddConfig.getKeystoreFilename()).getAbsolutePath());
        tls.setKeyStorePassword(ddConfig.getKeystorePassword());
        tls.setKeyManagerPassword(ddConfig.getKeyPassword());
        tls.setNeedClientAuth(true);
        if (ddConfig.getTruststoreFilename() != null) {
            tls.setTrustStorePath(FileUtilities.guardedAbsoluteFile(configRoot, ddConfig.getTruststoreFilename()).getAbsolutePath());
            tls.setTrustStorePassword(ddConfig.getTruststorePassword());
        }
        return new ServerConnector(candidate, tls);
    }

    public synchronized void stop() throws Exception {
        if (server != null) {
            server.stop();
            server = null;
            port = 0;
        }
    }

    public synchronized int getPort() {
        return port;
    }
}
