#!/bin/bash
set -e

# One container runs both processes: nginx serves the SPA and proxies /api and /q to
# the application, which only listens on loopback.
# The image carries two Quarkus builds because the datasource kind is a build-time
# decision; TIDECHECK_DATABASE selects one at startup (SQLite by default).
DATABASE="${TIDECHECK_DATABASE:-sqlite}"
if [ "$DATABASE" = "postgres" ] || [ "$DATABASE" = "postgresql" ]; then
    export QUARKUS_PROFILE="${QUARKUS_PROFILE:-prod}"
    NATIVE_BINARY=/opt/tidecheck/tidecheck-postgres
    JVM_APP=/opt/tidecheck/app-postgres/quarkus-run.jar
else
    export QUARKUS_PROFILE="${QUARKUS_PROFILE:-sqlite}"
    NATIVE_BINARY=/opt/tidecheck/tidecheck-sqlite
    JVM_APP=/opt/tidecheck/app-sqlite/quarkus-run.jar
fi
if [ -x "$NATIVE_BINARY" ]; then
    APP_ARGS=("$NATIVE_BINARY")
else
    APP_ARGS=(java -XX:MaxRAMPercentage=75.0 -jar "$JVM_APP")
fi
if [ "$#" -gt 0 ]; then
    APP_ARGS=("$@")
fi

# Optional subpath mount (for example /tidecheck): the SPA resolves its base from the
# injected <base href>, and the reverse proxy in front strips the prefix.
BASE_PATH="${TIDECHECK_BASE_PATH:-/}"
case "$BASE_PATH" in /*) ;; *) BASE_PATH="/$BASE_PATH" ;; esac
case "$BASE_PATH" in */) ;; *) BASE_PATH="$BASE_PATH/" ;; esac
NGINX_CONFIG=/etc/nginx/nginx.conf
CONFIG="$(cat "$NGINX_CONFIG")"
printf '%s' "${CONFIG//__TIDECHECK_BASE_PATH__/$BASE_PATH}" > /tmp/nginx.conf
NGINX_CONFIG=/tmp/nginx.conf

# -e stderr: the compiled default error log (/var/log/nginx/error.log) is not
# writable by the unprivileged user.
nginx -c "$NGINX_CONFIG" -e stderr -g 'daemon off;' &
NGINX_PID=$!

"${APP_ARGS[@]}" &
APP_PID=$!

terminate() {
    kill -TERM "$NGINX_PID" "$APP_PID" 2>/dev/null || true
}
trap terminate TERM INT

wait -n "$NGINX_PID" "$APP_PID"
STATUS=$?

terminate
wait "$NGINX_PID" "$APP_PID" 2>/dev/null || true
exit "$STATUS"
