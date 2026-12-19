#!/bin/sh
set -eu
APP_HOME=$(CDPATH='' cd -P -- "$(dirname -- "$0")" && pwd)
JAVA_CMD=${JAVA_HOME:+"$JAVA_HOME/bin/"}java
exec "$JAVA_CMD" -Dfile.encoding=UTF-8 -Dorg.gradle.appname=gradlew \
    -classpath "$APP_HOME/gradle/wrapper/gradle-wrapper.jar" \
    org.gradle.wrapper.GradleWrapperMain "$@"
