#!/usr/bin/env bash
# Build + test, logging to ${LOG:-/tmp/obapp-build.log} (run detached: systemd-run --user --collect --unit=obapp-build-N tools/build.sh; --collect so a failed one-off run doesn't linger as a 'broken service')
# Builds from several worktrees are serialised with /tmp/obapp-gradle.lock (little RAM on this laptop).
cd "$(dirname "$0")/.."
export JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64
LOG=${LOG:-/tmp/obapp-build.log}
flock /tmp/obapp-gradle.lock ./gradlew --no-daemon -Dorg.gradle.jvmargs=-Xmx1536m -Pkotlin.compiler.execution.strategy=in-process --max-workers=2 ${TASKS:-:app:testDebugUnitTest :app:assembleRelease} > "$LOG" 2>&1
echo EXIT=$? >> "$LOG"
