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
package org.openrepose.framework.test

import groovy.io.FileType
import org.apache.commons.io.FileUtils
import org.apache.commons.lang3.text.StrSubstitutor

import java.nio.file.Files
import java.nio.file.StandardCopyOption

/** Layers templates from the test resources into a Valve's configuration directory. */
class ReposeConfigurationProvider {
    private static final List<String> KEY_MATERIAL = ['.jks', '.p12', '.pfx', '.pem']

    File reposeConfigDir
    File configTemplatesDir

    ReposeConfigurationProvider(TestProperties properties) {
        this(properties.configDirectory, properties.configTemplates)
    }

    ReposeConfigurationProvider(String reposeConfigDir, String configTemplatesDir) {
        this.reposeConfigDir = new File(reposeConfigDir)
        this.configTemplatesDir = new File(configTemplatesDir)
    }

    void applyConfigs(String sourceFolder, Map params = [:], sleepTimeInSeconds = null) {
        def source = new File(configTemplatesDir, sourceFolder)
        if (!source.isDirectory()) {
            throw new IllegalArgumentException("Missing configuration directory: $source")
        }

        source.eachFileRecurse(FileType.FILES) { file ->
            def relative = source.toPath().relativize(file.toPath())
            def destination = reposeConfigDir.toPath().resolve(relative)
            Files.createDirectories(destination.parent)
            if (KEY_MATERIAL.any { file.name.toLowerCase(Locale.ROOT).endsWith(it) }) {
                Files.copy(file.toPath(), destination, StandardCopyOption.REPLACE_EXISTING)
            } else {
                Files.writeString(destination, StrSubstitutor.replace(Files.readString(file.toPath()), params))
            }
        }

        if (sleepTimeInSeconds instanceof Number && sleepTimeInSeconds > 0) {
            sleep(sleepTimeInSeconds * 1000)
        }
    }

    void cleanConfigDirectory() {
        if (reposeConfigDir.exists()) {
            FileUtils.cleanDirectory(reposeConfigDir)
        } else {
            Files.createDirectories(reposeConfigDir.toPath())
        }
    }

    File getSystemModel() {
        new File(reposeConfigDir, 'system-model.cfg.xml')
    }
}
