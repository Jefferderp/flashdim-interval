#!/usr/bin/env bash
set -euo pipefail
umask 077
: "${KEYSTORE_BASE64:?}" "${KEYSTORE_PASSWORD:?}" "${CERT_SHA256:?}" "${VERSION_CODE:?}" "${VERSION_NAME:?}"
[[ $CERT_SHA256 =~ ^[a-f0-9]{64}$ ]] || { echo 'Invalid CERT_SHA256'; exit 1; }
# Use the newest stable preinstalled SDK tools (no repository build tools).
tools=$(printf '%s\n' "$ANDROID_HOME"/build-tools/* | grep -E '/[0-9]+\.[0-9]+\.[0-9]+$' | sort -V | tail -1)
cd "$RUNNER_TEMP"
input=unsigned/app-release-unsigned.apk
[[ -f $input && ! -L $input ]]
mkdir signed
apk=signed/FlashDim-Interval.apk
badging=$("$tools/aapt2" dump badging "$input")
prefix="package: name='com.cyb3rko.flashdim' versionCode='$VERSION_CODE' versionName='$VERSION_NAME'"
[[ $badging == "$prefix"* && $badging != *application-debuggable* ]] || { echo 'Unexpected APK metadata'; exit 1; }
"$tools/zipalign" -c 4 "$input"
key=$(mktemp)
trap 'rm -f -- "$key"' EXIT
printf '%s' "$KEYSTORE_BASE64" | base64 --decode > "$key"
unset KEYSTORE_BASE64
"$tools/apksigner" sign --ks "$key" --ks-type PKCS12 --ks-key-alias interval \
  --ks-pass env:KEYSTORE_PASSWORD --key-pass env:KEYSTORE_PASSWORD \
  --v4-signing-enabled false --out "$apk" "$input"
rm -f -- "$key"
unset KEYSTORE_PASSWORD
certs=$("$tools/apksigner" verify --print-certs "$apk")
digest=$(sed -n 's/^.*certificate SHA-256 digest: //p' <<< "$certs" | sort -u)
[[ $digest == "$CERT_SHA256" ]] || { echo 'Unexpected signer'; exit 1; }
cd signed
sha256sum FlashDim-Interval.apk > SHA256SUMS
sha256sum -c SHA256SUMS
