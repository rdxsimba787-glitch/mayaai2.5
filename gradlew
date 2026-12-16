#!/bin/sh
# MAYA AI gradle launcher.
# The official gradle-wrapper.jar could not be bundled (it must be downloaded from Gradle).
# - If gradle/wrapper/gradle-wrapper.jar exists, the standard wrapper is used.
# - Otherwise the `gradle` command (8.9 recommended) from PATH is used.
# Run termux/setup.sh to generate the real wrapper jar automatically.
APP_HOME=$(cd "$(dirname "$0")" && pwd -P)
JAR="$APP_HOME/gradle/wrapper/gradle-wrapper.jar"
if [ -f "$JAR" ]; then
  exec java -classpath "$JAR" org.gradle.wrapper.GradleWrapperMain "$@"
elif command -v gradle >/dev/null 2>&1; then
  exec gradle "$@"
else
  echo "ERROR: gradle-wrapper.jar is missing and 'gradle' is not installed." >&2
  echo "Fix: run ./termux/setup.sh (it installs Gradle and creates the wrapper)." >&2
  exit 1
fi
