#!/usr/bin/env bash
# Build the signed 白い熊 暗記 release APK (full flavor, arm64-v8a) and stage it in ~/tmp.
#
#   tools/shiroikuma/build.sh [--clean]
#
# Raises BUILD_NUMBER and FORK_VERSION_CODE in gradle.properties by one (both are committed
# with the next commit; an empty BUILD_NUMBER, left by a sync onto a new base, becomes 000), reads the signing password from the gitignored keystore.properties,
# hands it to upstream's signingConfigs.release through its four environment variables, builds,
# checks the APK and copies it to ~/tmp/shiroikuma-anki_<version>_arm64-v8a.apk.
# Delivery to the phone is not done here (the after-build skill does it).
#
# --clean runs `./gradlew clean` first: after a rebase, or when resources or strings changed.
set -euo pipefail

cd "$(dirname "$0")/../.."
root=$PWD

props=$root/keystore.properties
[ -r "$props" ] || { echo "error: $props is missing (storeFile, storePassword, keyAlias, keyPassword)" >&2; exit 1; }
prop() { sed -n "s/^$1=//p" "$props" | head -1; }
KEYSTOREPATH=$(prop storeFile)
KEYSTOREPWD=$(prop storePassword)
KEYALIAS=$(prop keyAlias)
KEYPWD=$(prop keyPassword)
for v in KEYSTOREPATH KEYSTOREPWD KEYALIAS KEYPWD; do
    [ -n "${!v}" ] || { echo "error: $v is empty in $props" >&2; exit 1; }
done
[ -r "$KEYSTOREPATH" ] || { echo "error: keystore $KEYSTOREPATH not readable" >&2; exit 1; }
# Without these four the build silently signs with upstream's public test keystore.
export KEYSTOREPATH KEYSTOREPWD KEYALIAS KEYPWD

export JAVA_HOME=${JAVA_HOME_SHIROIKUMA:-/usr/lib/jvm/java-21-openjdk-amd64}   # Java 21–25
export ANDROID_HOME=$HOME/android-sdk ANDROID_SDK_ROOT=$HOME/android-sdk

# Raise the counter and the version code.
gp=$root/gradle.properties
build=$(sed -n 's/^BUILD_NUMBER=//p' "$gp")
code=$(sed -n 's/^FORK_VERSION_CODE=//p' "$gp")
grep -q '^BUILD_NUMBER=' "$gp" && [[ $build =~ ^[0-9]*$ && $code =~ ^[0-9]+$ ]] || { echo "error: BUILD_NUMBER/FORK_VERSION_CODE missing in $gp" >&2; exit 1; }
# An empty BUILD_NUMBER is what a sync onto a new upstream base leaves: the next build is +000.
if [ -z "$build" ]; then build=000; else build=$(printf '%03d' $((10#$build + 1))); fi
code=$((code + 1))
sed -i -e "s/^BUILD_NUMBER=.*/BUILD_NUMBER=$build/" -e "s/^FORK_VERSION_CODE=.*/FORK_VERSION_CODE=$code/" "$gp"

upstream=$(grep -oP '^\s*versionName = "\K[^"]+' AnkiDroid/build.gradle.kts | head -1)
version="$upstream+$build"
echo "building $version (version code $code)"

log=$(mktemp -t "shiroikuma-anki-build-$version.XXXXXX.txt")
stamp=$(mktemp -t shiroikuma-anki-build-stamp.XXXXXX)   # the log changes until the end
[ "${1:-}" = "--clean" ] && ./gradlew clean
if ! ./gradlew :AnkiDroid:assembleFullRelease -x lintVitalFullRelease 2>&1 | tee "$log"; then
    echo "error: gradle failed, log $log" >&2; exit 1
fi
if grep -qE 'error:|エラー:|FAILED' "$log"; then
    echo "error: the log reports errors: $log" >&2; exit 1
fi

apk=$(ls -t AnkiDroid/build/outputs/apk/full/release/*arm64-v8a*.apk | head -1)
[ "$apk" -nt "$stamp" ] || { echo "error: $apk is stale" >&2; exit 1; }

aapt2=$(ls "$HOME"/android-sdk/build-tools/*/aapt2 | sort -V | tail -1)
badging=$("$aapt2" dump badging "$apk")
grep -q "name='shiroikuma.anki'" <<<"$badging" || { echo "error: wrong package" >&2; exit 1; }
grep -q "versionName='$version'" <<<"$badging" || { echo "error: version name is not $version" >&2; exit 1; }
grep -q "versionCode='3$code'" <<<"$badging" || { echo "error: version code is not 3$code" >&2; exit 1; }
grep -q "application-label:'白い熊 暗記'" <<<"$badging" || { echo "error: wrong label" >&2; exit 1; }
# Signed with our key, not upstream's fallback test keystore.
want=$(keytool -J-Duser.language=en -list -v -keystore "$KEYSTOREPATH" -alias "$KEYALIAS" -storepass:env KEYSTOREPWD \
    | sed -n 's/^\s*SHA256: //p' | tr -d ':' | tr 'A-F' 'a-f')
have=$("$(dirname "$aapt2")/apksigner" verify --print-certs "$apk" \
    | sed -n 's/^.*Signer.*certificate SHA-256 digest: //p' | head -1)
[ -n "$want" ] && [ "$want" = "$have" ] || { echo "error: $apk is not signed with $KEYSTOREPATH" >&2; exit 1; }

out=$HOME/tmp/shiroikuma-anki_${version}_arm64-v8a.apk
[ -e "$out" ] && { echo "error: $out exists already; never overwritten" >&2; exit 1; }
mkdir -p "$HOME/tmp"
cp "$apk" "$out"
echo "built $out (versionName $version, versionCode 3$code)"
