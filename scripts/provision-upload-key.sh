#!/usr/bin/env bash
# Generates the ZoomArt Play *upload* key and wires it for local + CI release signing.
#
#   scripts/provision-upload-key.sh [--keystore PATH] [--alias NAME] [--github OWNER/REPO]
#
# - Creates a 4096-bit RSA PKCS12 upload keystore (refuses to overwrite an existing one).
# - Writes keystore.properties (git-ignored, chmod 600) for local `-PrequireReleaseSigning=true` builds.
# - With --github, stores ZOOMART_UPLOAD_KEYSTORE_BASE64 / _STORE_PASSWORD / _KEY_ALIAS / _KEY_PASSWORD as
#   GitHub Actions secrets through `gh secret set` (stdin; secrets never appear in argv or logs).
# - Prints the certificate SHA-256 so it can be registered with Play Console (Play App Signing).
#
# Passwords come from ZOOMART_UPLOAD_STORE_PASSWORD / ZOOMART_UPLOAD_KEY_PASSWORD when set, otherwise are
# prompted silently. Back the keystore up somewhere safe: losing an upload key requires a Play support reset.
set -euo pipefail

KEYSTORE="upload-keystore.jks"
ALIAS="upload"
GITHUB_REPO=""
while [ $# -gt 0 ]; do
  case "$1" in
    --keystore) KEYSTORE="$2"; shift 2 ;;
    --alias) ALIAS="$2"; shift 2 ;;
    --github) GITHUB_REPO="$2"; shift 2 ;;
    -h|--help) sed -n '2,15p' "$0"; exit 0 ;;
    *) echo "Unknown argument: $1" >&2; exit 2 ;;
  esac
done

command -v keytool >/dev/null || { echo "keytool (JDK 17) is required" >&2; exit 1; }
[ -e "$KEYSTORE" ] && { echo "Refusing to overwrite existing $KEYSTORE" >&2; exit 1; }

prompt_secret() { # name, var
  local v="${!2:-}"
  if [ -z "$v" ]; then
    read -r -s -p "$1: " v; echo >&2
    [ "${#v}" -ge 8 ] || { echo "Password must be at least 8 characters" >&2; exit 1; }
  fi
  printf '%s' "$v"
}
STORE_PW="$(prompt_secret 'Keystore password' ZOOMART_UPLOAD_STORE_PASSWORD)"
KEY_PW="$(prompt_secret 'Key password' ZOOMART_UPLOAD_KEY_PASSWORD)"
DNAME="${ZOOMART_DNAME:-CN=ZoomArt Upload, O=Strong Fab and Repair, C=US}"

STORE_PW_ENV="$STORE_PW" KEY_PW_ENV="$KEY_PW" keytool -genkeypair -v -storetype PKCS12 \
  -keystore "$KEYSTORE" -alias "$ALIAS" -keyalg RSA -keysize 4096 -validity 9125 \
  -dname "$DNAME" -storepass:env STORE_PW_ENV -keypass:env KEY_PW_ENV >/dev/null

umask 077
cat > keystore.properties <<PROPS
storeFile=$KEYSTORE
storePassword=$STORE_PW
keyAlias=$ALIAS
keyPassword=$KEY_PW
PROPS
chmod 600 keystore.properties "$KEYSTORE"
echo "Wrote $KEYSTORE and keystore.properties (both git-ignored)."

echo "Certificate SHA-256 (register with Play Console):"
STORE_PW_ENV="$STORE_PW" keytool -list -v -keystore "$KEYSTORE" -alias "$ALIAS" -storepass:env STORE_PW_ENV | grep -m1 "SHA256:" || true

if [ -n "$GITHUB_REPO" ]; then
  command -v gh >/dev/null || { echo "gh CLI required for --github" >&2; exit 1; }
  base64 -w0 "$KEYSTORE" 2>/dev/null | gh secret set ZOOMART_UPLOAD_KEYSTORE_BASE64 -R "$GITHUB_REPO" \
    || base64 "$KEYSTORE" | tr -d '\n' | gh secret set ZOOMART_UPLOAD_KEYSTORE_BASE64 -R "$GITHUB_REPO"
  printf '%s' "$STORE_PW" | gh secret set ZOOMART_UPLOAD_STORE_PASSWORD -R "$GITHUB_REPO"
  printf '%s' "$ALIAS"    | gh secret set ZOOMART_UPLOAD_KEY_ALIAS -R "$GITHUB_REPO"
  printf '%s' "$KEY_PW"   | gh secret set ZOOMART_UPLOAD_KEY_PASSWORD -R "$GITHUB_REPO"
  echo "Stored 4 Actions secrets on $GITHUB_REPO. CI will now run signed release builds (-PrequireReleaseSigning=true)."
fi
