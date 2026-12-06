#!/bin/sh
# Compiles main + tests with the JDK only (no third-party dependencies).
set -e
cd "$(dirname "$0")/.."
rm -rf build && mkdir -p build/classes build/test-classes
javac --release 21 -Xlint:all -Werror -d build/classes $(find src -name '*.java')
if [ -d tests ]; then
  javac --release 21 -Xlint:all -Werror -cp build/classes -d build/test-classes $(find tests -name '*.java')
fi
echo "build ok"
