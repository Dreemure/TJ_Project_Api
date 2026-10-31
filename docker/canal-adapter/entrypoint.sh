#!/bin/bash
set -euo pipefail

base=/opt/canal/canal-adapter
cd "$base"

rm -f bin/adapter.pid

# JAVA_OPTS is intentionally expanded as separate JVM arguments.
exec java \
  ${JAVA_OPTS:--Xms128m -Xmx512m -XX:MaxMetaspaceSize=192m} \
  -DappName=canal-adapter \
  -Djava.awt.headless=true \
  -Djava.net.preferIPv4Stack=true \
  -Dfile.encoding=UTF-8 \
  -classpath "conf:lib/*" \
  com.alibaba.otter.canal.adapter.launcher.CanalAdapterApplication
