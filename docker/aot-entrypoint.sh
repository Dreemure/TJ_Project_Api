#!/bin/sh
set -eu

cache_file=/app/aot/app.aot
if [ ! -s "$cache_file" ]; then
    echo "AOT cache is missing: $cache_file" >&2
    exit 1
fi

start_class="$(cat /app/start-class)"
runtime_classpath="$(cat /app/classpath)"
exec java -cp "$runtime_classpath" "$start_class" "$@"
