#!/usr/bin/env bash
# USED ONCE, on 23 Dec 2026 (build 88): it made app/signing/cinematv-2.p12 and app/signing/lineage.bin. Never run it
# again for this app: TVs that have 1.53 or later trust only that new key, so a second new key couldn't update them.
# Kept as the record of how the key and the record were made.
# Makes the app's new signing key, and the record in which the original key vouches for it (APK Signature Scheme v3
# key rotation). Usage: make-key.sh <new-key.p12> <record.bin>, with the new key's password in NEW_KEY_PASSWORD.
# - The new key is locked with that password: 1,000,000 rounds per guess, for the key and the integrity check alike.
# - In the record the original key keeps "installed data" (a TV moves to the new key and keeps the app's data) and
#   has no "rollback" (once a TV has a version signed with the new key, the original key can't update it any more).
set -euo pipefail
KS=$1; RECORD=$2
PW=${NEW_KEY_PASSWORD:-}
if [ "${#PW}" -lt 24 ]; then echo "::error::The new key's password (SIGNING_PASSWORD) must be at least 24 characters."; exit 1; fi
if [ -e "$KS" ] || [ -e "$RECORD" ]; then echo "::error::A new key or record is already there: nothing made."; exit 1; fi
BT=$(ls -d "$ANDROID_HOME"/build-tools/* | sort -V | tail -1)
# the original key's password is the one already written in app/build.gradle.kts
OLD_PW=$(sed -n 's/.*storePassword = "\(.*\)".*/\1/p' app/build.gradle.kts | head -1); export OLD_PW
keytool -genkeypair -keystore "$KS" -storetype PKCS12 -storepass:env NEW_KEY_PASSWORD -alias cinematv2 \
  -keyalg RSA -keysize 4096 -validity 10000 -dname "CN=Cinemana TV 2026, O=Personal, C=IQ" \
  -J-Dkeystore.pkcs12.keyPbeIterationCount=1000000 -J-Dkeystore.pkcs12.macIterationCount=1000000
"$BT/apksigner" rotate --out "$RECORD" \
  --old-signer --ks app/cinematv.keystore --ks-key-alias cinematv --ks-pass env:OLD_PW --key-pass env:OLD_PW \
  --set-installed-data true --set-rollback false \
  --new-signer --ks "$KS" --ks-key-alias cinematv2 --ks-pass env:NEW_KEY_PASSWORD
"$BT/apksigner" lineage --in "$RECORD" --print-certs -v | grep -E "certificate DN|certificate SHA-256|capability"
