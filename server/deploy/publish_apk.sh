#!/usr/bin/env bash
set -euo pipefail

# Usage: ./publish_apk.sh <version_name 0.y.z> <notes> [min_required_version_code]
# Example: ./publish_apk.sh 0.2.1 "Fix Bluetooth sync drift"

VERSION_NAME="${1:?Pass versionName like 0.2.1}"
NOTES="${2:-JamWave update v${VERSION_NAME}}"
MIN_REQ_CODE="${3:-1}"

IFS='.' read -r MAJOR MINOR PATCH <<< "${VERSION_NAME}"
if [[ -z "${MAJOR}" || -z "${MINOR}" || -z "${PATCH}" ]]; then
  echo "Invalid semantic version '${VERSION_NAME}' (expected x.y.z)" >&2
  exit 1
fi
VERSION_CODE=$(( MAJOR * 10000 + MINOR * 100 + PATCH ))

SCRIPT_DIR="$(cd "$(dirname "$0")" && pwd)"
ROOT_DIR="$(cd "${SCRIPT_DIR}/../.." && pwd)"
RELEASE_APK="${ROOT_DIR}/android/app/build/outputs/apk/release/app-release.apk"
APK_PATH="${JAMWAVE_APK_PATH:-${RELEASE_APK}}"
KEY_PATH="${JAMWAVE_SSH_KEY:?Set JAMWAVE_SSH_KEY to the path of the VM SSH private key}"
VM_HOST="${JAMWAVE_VM_HOST:?Set JAMWAVE_VM_HOST, e.g. ubuntu@<your-server-ip>}"

if [[ ! -f "${APK_PATH}" ]]; then
  echo "APK not found at ${APK_PATH}. Run ./gradlew assembleRelease first." >&2
  exit 1
fi

SHA256="$(shasum -a 256 "${APK_PATH}" | awk '{print $1}')"
SIZE_BYTES="$(wc -c < "${APK_PATH}" | tr -d ' ')"

TMP_JSON="$(mktemp)"
cat > "${TMP_JSON}" <<EOF
{
  "latestVersionCode": ${VERSION_CODE},
  "latestVersionName": "${VERSION_NAME}",
  "minRequiredVersionCode": ${MIN_REQ_CODE},
  "apkUrl": "/downloads/jamwave-latest.apk",
  "sha256": "${SHA256}",
  "sizeBytes": ${SIZE_BYTES},
  "notes": $(python3 -c 'import json,sys; print(json.dumps(sys.argv[1]))' "${NOTES}")
}
EOF

mkdir -p "${ROOT_DIR}/web/downloads"
cp "${APK_PATH}" "${ROOT_DIR}/web/downloads/jamwave-latest.apk"
cp "${TMP_JSON}" "${ROOT_DIR}/web/version.json"

ssh -i "${KEY_PATH}" -o ConnectTimeout=15 "${VM_HOST}" "mkdir -p /home/ubuntu/jamwave-releases"
scp -i "${KEY_PATH}" -o ConnectTimeout=15 "${APK_PATH}" "${VM_HOST}:/home/ubuntu/jamwave-releases/jamwave-latest.apk"
scp -i "${KEY_PATH}" -o ConnectTimeout=15 "${TMP_JSON}" "${VM_HOST}:/home/ubuntu/jamwave-releases/version.json"
rm -f "${TMP_JSON}"

if [[ -n "${JAMWAVE_CF_PROJECT:-}" ]]; then
  npx --yes wrangler pages deploy "${ROOT_DIR}/web" --project-name="${JAMWAVE_CF_PROJECT}"
fi

echo "Published JamWave v${VERSION_NAME} (code ${VERSION_CODE}, ${SIZE_BYTES} bytes, sha256=${SHA256})"
