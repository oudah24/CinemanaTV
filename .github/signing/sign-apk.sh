#!/usr/bin/env bash
# Signs the app with the original key (app/cinematv.keystore) for Android 8.1 and older and the new key for Android 9
# and newer, with the record (APK Signature Scheme v3 key rotation); then checks the result and fails if anything
# isn't as expected, so nothing unexpected is ever published.
# Usage: sign-apk.sh <in.apk> <out.apk> <new-key.p12> <record.bin>, with the new key's password in NEW_KEY_PASSWORD.
set -euo pipefail
IN=$1; OUT=$2; KS=$3; RECORD=$4
ORIGINAL=1c9ff4f63e92caa765e00e107aa1fa6e7ebba8521df376329dc21b4fac603f87   # app/cinematv.keystore's certificate (SHA-256)
NEW=71545bc339323c09ca8fa929c384291ac19a686d5af515ddc43f1361706d8060        # app/signing/cinematv-2.p12's (made 23 Dec 2026)
if [ -z "${NEW_KEY_PASSWORD:-}" ]; then echo "::error::The SIGNING_PASSWORD secret is missing: the app can't be signed with its new key."; exit 1; fi
BT=$(ls -d "$ANDROID_HOME"/build-tools/* | sort -V | tail -1)
OLD_PW=$(sed -n 's/.*storePassword = "\(.*\)".*/\1/p' app/build.gradle.kts | head -1); export OLD_PW
"$BT/apksigner" sign --out "$OUT" \
  --ks app/cinematv.keystore --ks-key-alias cinematv --ks-pass env:OLD_PW --key-pass env:OLD_PW \
  --next-signer --ks "$KS" --ks-key-alias cinematv2 --ks-pass env:NEW_KEY_PASSWORD \
  --lineage "$RECORD" --rotation-min-sdk-version 28 "$IN"
# the first line holding $1: its last word (reads everything, so nothing upstream is cut short)
first() { awk -v k="$1" 'index($0, k) && !d { print $NF; d = 1 }'; }
OLDER=$("$BT/apksigner" verify --print-certs --max-sdk-version 27 "$OUT" | first "certificate SHA-256 digest")
NEWER=$("$BT/apksigner" verify --print-certs --min-sdk-version 28 "$OUT" | first "certificate SHA-256 digest")
REC=$("$BT/apksigner" lineage --in "$OUT" --print-certs -v)
R1=$(printf '%s\n' "$REC" | first "Signer #1 in lineage certificate SHA-256")
R2=$(printf '%s\n' "$REC" | first "Signer #2 in lineage certificate SHA-256")
ROLLBACK=$(printf '%s\n' "$REC" | first "Has rollback capability")
DATA=$(printf '%s\n' "$REC" | first "Has installed data capability")
"$BT/zipalign" -c -P 16 4 "$OUT" > /dev/null || { echo "::error::The native libraries lost their 16 KB alignment."; exit 1; }
echo "Android 8.1 and older: $OLDER"
echo "Android 9 and newer:   $NEWER"
echo "Record: $R1 -> $R2 (original key: rollback $ROLLBACK, installed data $DATA)"
# (a rehearsal with a throwaway key passes NEW_KEY_EXPECTED=any; real builds accept only the app's new key)
if [ "${NEW_KEY_EXPECTED:-$NEW}" != "any" ] && [ "$NEWER" != "${NEW_KEY_EXPECTED:-$NEW}" ]; then
  echo "::error::Android 9 and newer would see an unexpected key ($NEWER): stopped, nothing published."; exit 1
fi
if [ "$OLDER" != "$ORIGINAL" ] || [ "$R1" != "$ORIGINAL" ] || [ -z "$NEWER" ] || [ "$NEWER" = "$ORIGINAL" ] \
   || [ "$NEWER" != "$R2" ] || [ "$ROLLBACK" != "false" ] || [ "$DATA" != "true" ]; then
  echo "::error::The signed app isn't as expected: stopped, nothing published."; exit 1
fi
echo "Signed and checked: the original key for Android 8.1 and older, the new key for Android 9 and newer."
