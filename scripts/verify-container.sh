#!/usr/bin/env bash
# SPDX-License-Identifier: Apache-2.0
set -euo pipefail

image="${1:?Usage: verify-container.sh IMAGE EXPECTED_VERSION}"
expected_version="${2:?Expected application version is required}"
smoke_dir="$(mktemp -d)"
smoke_container="repose-image-smoke-$$"
cleanup() {
    docker rm --force --volumes "$smoke_container" >/dev/null 2>&1 || true
    rm -rf "$smoke_dir"
}
trap cleanup EXIT

# Verify the staged runtime contract as the image's non-root user.
docker run --rm --entrypoint /bin/sh "$image" -exc '
    test "$(id -un)" = repose
    test ! -w /usr/share/repose
    test -x /usr/share/repose/filters
    test ! -w /usr/share/repose/filters
    test -r /usr/share/repose/repose.jar
    test ! -w /usr/share/repose/repose.jar
    for bundle in filter-bundle extensions-filter-bundle experimental-filter-bundle; do
        archive="/usr/share/repose/filters/$bundle-$1.ear"
        test -r "$archive"
        test ! -w "$archive"
    done
    for config in container.cfg.xml system-model.cfg.xml log4j2.xml; do
        test -r "/etc/repose/$config"
        test -r "/etc/repose/examples/$config"
    done
    for package in repose repose-filter-bundle repose-extensions-filter-bundle repose-experimental-filter-bundle; do
        for notice in LICENSE.txt CONTRIBUTORS.txt DEPENDENCIES.txt; do
            test -r "/usr/share/doc/$package/$notice"
        done
    done
    test -r /usr/share/doc/repose/ICU-LICENSE.txt
    test -r /etc/repose/examples/empty-request-filter.cfg.xml
    test -w /etc/repose
    test -w /var/repose
    test -w /var/log/repose
    if grep -Fq "@docsHome@" /etc/repose/container.cfg.xml; then
        echo "Unexpanded configuration token" >&2
        exit 1
    fi
' sh "$expected_version"

docker run --rm --entrypoint java "$image" -version >"$smoke_dir/java.txt" 2>&1
cat "$smoke_dir/java.txt"
grep -Fq 'version "27.0.1.1"' "$smoke_dir/java.txt"
grep -Fq 'Temurin-27.0.1.1+4 (build 27.0.1.1+4)' "$smoke_dir/java.txt"
# The current Valve launcher returns 1 after printing informational options.
set +e
docker run --rm --entrypoint java "$image" -jar /usr/share/repose/repose.jar --version >"$smoke_dir/version.txt" 2>&1
version_status=$?
set -e
cat "$smoke_dir/version.txt"
if [[ "$version_status" != 0 && "$version_status" != 1 ]]; then
    exit "$version_status"
fi
grep -F "$expected_version" "$smoke_dir/version.txt"

cat >"$smoke_dir/system-model.cfg.xml" <<'XML'
<system-model xmlns="http://docs.openrepose.org/repose/system-model/v2.0">
    <nodes>
        <node id="smoke-node" hostname="localhost" http-port="8080"/>
    </nodes>
    <filters>
        <filter name="echo"/>
    </filters>
    <destinations>
        <endpoint id="unused" default="true" protocol="http" hostname="localhost" port="9999"/>
    </destinations>
</system-model>
XML
chmod 755 "$smoke_dir"
chmod 644 "$smoke_dir/system-model.cfg.xml"
docker run --detach --name "$smoke_container" --publish 127.0.0.1::8080 \
    --mount "type=bind,src=$smoke_dir/system-model.cfg.xml,dst=/etc/repose/system-model.cfg.xml,readonly" \
    "$image" >/dev/null
smoke_address="$(docker port "$smoke_container" 8080/tcp)"

for attempt in {1..45}; do
    if curl --silent --show-error --max-time 2 \
        --header 'X-Repose-Smoke: ready' --dump-header "$smoke_dir/http.txt" \
        --output /dev/null "http://$smoke_address/" 2>"$smoke_dir/curl.txt" && \
        grep -Eq '^HTTP/[0-9.]+ 200' "$smoke_dir/http.txt" && \
        grep -qi 'X-Repose-Smoke: ready' "$smoke_dir/http.txt"; then
        cat "$smoke_dir/http.txt"
        printf 'Temurin 27.0.1.1+4, Repose %s, and packaged Echo filter passed.\n' "$expected_version"
        exit 0
    fi
    if [[ "$(docker inspect --format '{{.State.Running}}' "$smoke_container")" != true ]]; then
        break
    fi
    sleep 1
done
cat "$smoke_dir/http.txt" || true
cat "$smoke_dir/curl.txt" || true
docker logs "$smoke_container"
exit 1
