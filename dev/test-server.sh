#!/bin/sh
# Private Lemmy server on this computer only, for testing accounts.
#   ./test-server.sh start   create it, fill it and connect a phone over USB
#   ./test-server.sh stop    remove it with all its data
# The debug app accepts "localhost:8536" as a server. Test logins are in lemmy.hjson and seed.py.
set -e
cd "$(dirname "$0")"
case "$1" in
start)
    podman pod create --name lif-test -p 127.0.0.1:8536:8536 >/dev/null
    podman run -d --pod lif-test --name lif-test-db -e POSTGRES_USER=lemmy -e POSTGRES_PASSWORD=lemmy \
        docker.io/library/postgres:17-alpine >/dev/null
    until podman exec lif-test-db pg_isready -q -h 127.0.0.1 -U lemmy; do sleep 0.5; done
    podman run -d --pod lif-test --name lif-test-pictures -v ./fake-pictrs.py:/fake-pictrs.py:ro,Z \
        docker.io/library/python:3.11-slim python3 /fake-pictrs.py >/dev/null
    podman run -d --pod lif-test --name lif-test-lemmy -v ./lemmy.hjson:/config/config.hjson:ro,Z \
        docker.io/dessalines/lemmy:0.19.22 >/dev/null
    python3 seed.py
    adb reverse tcp:8536 tcp:8536 || echo "No phone connected"
    ;;
stop) podman pod rm -f lif-test; adb reverse --remove tcp:8536 2>/dev/null || true ;;
*) echo "usage: $0 start|stop"; exit 1 ;;
esac
