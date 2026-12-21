#!/usr/bin/env bash
# Publish a new GitHub release APK with zsp, Python 3 and GnuPG on Linux.
# --check needs only the public key. --setup creates or renews the proof.
set -euo pipefail
umask 077
ulimit -c 0

usage() {
    printf 'Usage: %s [--check | --setup]\n' "$0"
    cat <<'HELP'
  --check  Compare the latest GitHub release APK with Zapstore without signing.
  --setup  Open the zsp wizard to create or renew the developer proof.

With no options, publish only a higher Android version code. GnuPG unlocks
thenfold.env.gpg only when signing is needed. Keep it with thenfold.npub
in the zapstore/thenfold directory under XDG_CONFIG_HOME (default ~/.config).
HELP
}

(( $# <= 1 )) || { usage >&2; exit 2; }
case ${1:-} in
    --help|-h) usage; exit 0 ;;
    ''|--check|--setup) ;;
    *) usage >&2; exit 2 ;;
esac

project=$(cd -- "$(dirname -- "$0")" && pwd)
config="$project/zapstore.yml"
keys="${XDG_CONFIG_HOME:-$HOME/.config}/zapstore/thenfold"
zsp="$HOME/.local/bin/zsp"
if [[ ! -x $zsp ]]; then
    zsp=$(command -v zsp) || { echo 'Install zsp 2.2 or later.' >&2; exit 1; }
fi

if [[ ! -r $keys/thenfold.npub ]]; then
    printf 'Missing public key at %s/thenfold.npub.\n' "$keys" >&2
    exit 1
fi
unset SIGN_WITH HOTBOX_SOCKET HOTBOX_PIN
cd -- "$keys"
export GOMAXPROCS=1

# Check the public proof and the certificate pinned in the F-Droid metadata
# before asking GnuPG to unlock the private key.
if [[ ${1:-} != --setup ]]; then
    status=$("$zsp" check --json "$config")
    certificate=$(awk '/^AllowedAPKSigningKeys:/ {print $2}' "$project/metadata/de.thenfold.android.yml")
    hash=$(python3 -c '
import json, re, sys
try:
    result = json.load(sys.stdin)
except ValueError:
    sys.exit("Invalid response from zsp check.")
if not result["ok"]:
    sys.exit(result["error"])
apk = result["apk"]
if (apk["app_id"] != "de.thenfold.android" or
        not re.fullmatch("[0-9a-f]{64}", sys.argv[1]) or apk["certificate_hash"] != sys.argv[1]):
    sys.exit("Unexpected Android package or signing certificate.")
proof = result["proof"] or {}
if proof.get("owner") != sys.argv[2]:
    sys.exit("No active proof for this key. Run zapstore-update.sh --setup.")
if not re.fullmatch("[0-9a-f]{64}", apk["hash"]):
    sys.exit("Invalid APK hash.")
print("GitHub {version_name} (code {version_code})".format(**apk), file=sys.stderr)
print("Zapstore version code", result["published_version_code"], file=sys.stderr)
print("Developer proof expires", proof["expires_at"], file=sys.stderr)
if apk["version_code"] > result["published_version_code"]:
    print(apk["hash"])
' "$certificate" "$(<thenfold.npub)" <<< "$status")
    if [[ -z $hash ]]; then
        echo 'No newer Android release to publish.'
        exit 0
    fi
    if [[ ${1:-} == --check ]]; then
        echo 'A new Android release is available.'
        exit 0
    fi
fi

# Keep the decrypted .env in a private runtime directory for this command.
# zsp reads it directly. No secret goes into a command argument or the project.
work=$(mktemp -d "${XDG_RUNTIME_DIR:-/dev/shm}/thenfold-zsp.XXXXXXXX")
trap 'rm -rf -- "$work"' EXIT
cd -- "$work"
gpg --quiet --no-symkey-cache --output .env --decrypt "$keys/thenfold.env.gpg"

if [[ ${1:-} == --setup ]]; then
    # The interactive wizard looks for this exact filename in its working directory.
    cp -- "$config" zapstore.yaml
    cp -R -- "$project/fastlane" .
    printf 'Accept the GitHub source. For the signing keystore, enter\n%s\n' "$project/build/thenfold-release.p12"
    "$zsp"
else
    # Pin the download even if GitHub changes between check and publish.
    "$zsp" publish --skip-preview --apk-hash "$hash" "$config"
fi
