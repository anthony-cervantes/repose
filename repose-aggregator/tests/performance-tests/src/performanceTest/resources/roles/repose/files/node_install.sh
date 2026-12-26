#!/bin/sh
#
#_=_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_=
#Repose
#_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-
#Copyright (C) 2010 - 2015 Rackspace US, Inc.
#_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-
#Licensed under the Apache License, Version 2.0 (the "License");
#you may not use this file except in compliance with the License.
#You may obtain a copy of the License at
#
#     http://www.apache.org/licenses/LICENSE-2.0
#
#Unless required by applicable law or agreed to in writing, software
#distributed under the License is distributed on an "AS IS" BASIS,
#WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
#See the License for the specific language governing permissions and
#limitations under the License.
#=_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_=_
#

set -eu

repose_node_version=${REPOSE_NODE_VERSION:-22.23.4}
case "$(uname -m)" in
    x86_64) repose_node_arch=x64 ;;
    aarch64|arm64) repose_node_arch=arm64 ;;
    *) echo "Unsupported Node.js architecture" >&2; exit 1 ;;
esac

repose_node_archive="node-v$repose_node_version-linux-$repose_node_arch"
repose_node_staging=$(mktemp -d)
trap 'rm -rf "$repose_node_staging"' 0
cd "$repose_node_staging"
wget -q "https://nodejs.org/dist/v$repose_node_version/$repose_node_archive.tar.gz"
wget -q "https://nodejs.org/dist/v$repose_node_version/SHASUMS256.txt"
sha256sum --check --ignore-missing SHASUMS256.txt

mkdir -p /usr/local/lib /usr/local/bin
tar -xzf "$repose_node_archive.tar.gz" -C /usr/local/lib
ln -sfn "/usr/local/lib/$repose_node_archive" /usr/local/lib/node-current
ln -sfn ../lib/node-current/bin/node /usr/local/bin/node
ln -sfn ../lib/node-current/bin/npm /usr/local/bin/npm
