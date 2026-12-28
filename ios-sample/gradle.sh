#!/bin/sh
# Starts Gradle for a build in Xcode. Xcode does not know the Java that Android Studio brings.
set -e
cd "$(dirname "$0")/.."
if [ -z "$JAVA_HOME" ]; then
  for studio in "$HOME/Applications/Android Studio.app" "/Applications/Android Studio.app"; do
    if [ -d "$studio/Contents/jbr/Contents/Home" ]; then
      export JAVA_HOME="$studio/Contents/jbr/Contents/Home"
    fi
  done
fi
exec ./gradlew "$@"
