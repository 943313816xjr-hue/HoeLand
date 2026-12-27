#!/bin/sh
# macOS / Linux, JDK 17+, curl
set -eu
cd "$(dirname "$0")"
mkdir -p build
api="build/spigot-1.13.2-shaded.jar"
if [ ! -f "$api" ]; then
  curl -fsSL --retry 2 'https://hub.spigotmc.org/nexus/content/repositories/snapshots/org/spigotmc/spigot-api/1.13.2-R0.1-SNAPSHOT/spigot-api-1.13.2-R0.1-20190423.030901-214-shaded.jar' -o "$api.part"
  mv "$api.part" "$api"
fi
hash=7f16405652a4d8adbdb3aac0ec39e5daa637312a9391b4137fe4db603d946274
if command -v sha256sum >/dev/null; then
  echo "$hash  $api" | sha256sum -c -
else
  echo "$hash  $api" | shasum -a 256 -c -
fi
rm -rf build/classes build/test
mkdir -p build/classes build/test
javac --release 8 -Xlint:-options -encoding UTF-8 -cp "$api" -d build/classes src/main/java/dev/hoeland/*.java
cp src/main/resources/*.yml build/classes/
plugin=build/HoeLand-2.0.0-beta.6.jar
jar cf "$plugin" -C build/classes .
javac --release 8 -Xlint:-options -encoding UTF-8 -cp "$api:$plugin" -d build/test src/test/java/dev/hoeland/*.java
java -cp "$api:$plugin:build/test" dev.hoeland.Checks events
java -cp "$api:$plugin:build/test" dev.hoeland.InventorySmoke
echo "$plugin"
