#!/usr/bin/env bash
# Build + test, logging to /tmp/obapp-build.log (run detached: systemd-run --user --unit=obapp-build-N tools/build.sh)
cd /mnt/ssd/michael/openbanners-app
export JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64
./gradlew --no-daemon -Dorg.gradle.jvmargs=-Xmx1536m --max-workers=2 ${TASKS:-:app:testDebugUnitTest :app:assembleRelease} > /tmp/obapp-build.log 2>&1
echo EXIT=$? >> /tmp/obapp-build.log
