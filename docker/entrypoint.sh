#!/bin/bash
set -e

# One container runs both processes: nginx serves the SPA and proxies /api and /q to
# the application, which only listens on loopback.
nginx -g 'daemon off;' &
NGINX_PID=$!

"$@" &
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
