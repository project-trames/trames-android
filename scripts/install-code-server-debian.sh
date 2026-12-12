#!/bin/sh
# SPDX-License-Identifier: GPL-3.0-or-later
# Run in an arm64 Debian guest. Keep the vendor archive and system Node intact.
set -eu
archive=${1:?Pass code-server-4.141.0-linux-arm64.tar.gz}
base=/opt/trames-code-server
link=/usr/local/bin/code-server
if [ -e "$base" ] || [ -L "$base" ] || command -v code-server >/dev/null || [ -L "$link" ] || [ -e "$link" ]; then
    echo "Existing installation found. Refusing to overwrite it." >&2
    exit 1
fi
digest=e5cc78da1d631c6cf6162f9b18eeaa8ee9d3239e1a88bb99d0602cdc5fa1852d
test "$(sha256sum < "$archive" | cut -d' ' -f1)" = "$digest" || { echo 'Archive checksum mismatch' >&2; exit 1; }
mkdir -p /opt /usr/local/bin
stage=$(mktemp -d /opt/trames-code.XXXXXX)
trap 'rm -rf "$stage"' EXIT
tar -xzf "$archive" --strip-components=1 -C "$stage"
# Apply the Trames handshake change to the checked 4.141.0 wrapper only.
sed -i 's|^const timeoutInterval = 10000; .*|const configuredTimeout = Number(process.env.CODE_SERVER_HANDSHAKE_TIMEOUT_MS); const timeoutInterval = Number.isInteger(configuredTimeout) \&\& configuredTimeout >= 10000 \&\& configuredTimeout <= 600000 ? configuredTimeout : 10000;|' "$stage/out/node/wrapper.js"
(cd "$stage" && echo '584989bad638e8c1eb51e29cd3cd574dc82529ba828b378f5dfd98ce806293b4  out/node/wrapper.js' | sha256sum -c -)
cat >"$stage/settings.json" <<'JSON'
{
  "chat.disableAIFeatures": true,
  "workbench.startupEditor": "none",
  "workbench.secondarySideBar.defaultVisibility": "hidden",
  "application.shellEnvironmentResolutionTimeout": 120,
  "extensions.autoCheckUpdates": false,
  "extensions.autoUpdate": false,
  "telemetry.telemetryLevel": "off",
  "terminal.integrated.shellIntegration.enabled": false
}
JSON
cat >"$stage/launch" <<'SCRIPT'
#!/bin/sh
set -eu
base=/opt/trames-code-server
data=$HOME/.local/share/trames-code-server
for scope in User Machine; do
    mkdir -p "$data/$scope"
    if [ ! -e "$data/$scope/settings.json" ]; then
        cp "$base/settings.json" "$data/$scope/settings.json"
    fi
done
export VSCODE_CLI=1 CODE_SERVER_HANDSHAKE_TIMEOUT_MS=300000
export NODE_OPTIONS="${NODE_OPTIONS:+$NODE_OPTIONS }--jitless"
exec "$base/bin/code-server" --user-data-dir "$data" --bind-addr 127.0.0.1:8080 \
    --disable-telemetry --disable-update-check "$@"
SCRIPT
chmod 755 "$stage/launch" "$stage"
mv "$stage" "$base"
trap - EXIT
ln -s "$base/launch" "$link"
