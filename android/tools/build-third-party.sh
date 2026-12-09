#!/usr/bin/env bash
# Builds the Severed Chains support libraries from upstream source for Android (ART needs Java 21 class files;
# Maven Central ships Java 25 builds). Output: android/engine/libs/*.jar (gitignored).
#
# Usage (Git Bash): JAVA_HOME=<jdk21> android/tools/build-third-party.sh
set -euo pipefail

here="$(cd "$(dirname "$0")/.." && pwd)"
work="$here/build/third_party"
libs="$here/engine/libs"
mkdir -p "$work" "$libs"

# name | repo | commit | version | patch (optional)
pins=(
  "Mod-Loader|https://github.com/Legend-of-Dragoon-Modding/Mod-Loader.git|c692134|4.3.5|mod-loader-4.3.5-android.patch"
  "Script-Recompiler|https://github.com/Legend-of-Dragoon-Modding/Script-Recompiler.git|3433e6f|0.7.11|"
  "Dig-Dabas|https://github.com/Legend-of-Dragoon-Modding/Dig-Dabas.git|4c1fbfe|0.0.1|"
)

cat > "$work/java21.gradle" <<'EOF'
// Forces Java 21 bytecode; the sources don't use Java 22+ language features.
allprojects {
  afterEvaluate {
    plugins.withId('java') {
      java {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
      }
    }
  }
}
EOF

for pin in "${pins[@]}"; do
  IFS='|' read -r name repo commit version patch <<< "$pin"
  dir="$work/$name"
  if [ ! -d "$dir/.git" ]; then
    git clone -q "$repo" "$dir"
  fi
  git -C "$dir" fetch -q origin
  git -C "$dir" checkout -q --force "$commit"
  git -C "$dir" clean -qfdx
  if [ -n "$patch" ]; then
    git -C "$dir" apply --whitespace=nowarn "$here/third_party/$patch"
  fi
  (cd "$dir" && ./gradlew --no-daemon -q -I "$work/java21.gradle" jar)
  jar="$(ls "$dir"/build/libs/*.jar | grep -v -E -- '-(sources|javadoc)\.jar$' | head -n1)"
  out="$libs/$(echo "$name" | tr 'A-Z' 'a-z')-$version-android.jar"
  cp "$jar" "$out"
  echo "$name $commit -> $(basename "$out")"
done
