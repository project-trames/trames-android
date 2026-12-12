# code-server on ARM64 Debian

The optional [installer](../scripts/install-code-server-debian.sh) runs as root
in a Trames Debian terminal. Supply the original
[4.141.0 Linux ARM64 archive](https://github.com/coder/code-server/releases/tag/v4.141.0).
The installer checks its SHA-256 digest, keeps the archive intact and refuses
to replace an existing installation.

```sh
sh install-code-server-debian.sh code-server-4.141.0-linux-arm64.tar.gz
mkdir -p ~/project
code-server ~/project
```

Keep the terminal open. In Trames open a browser tab and choose port 8080.
Use the password from the code-server configuration under
`~/.config/code-server/config.yaml` on first login. Keep the loopback binding
and password authentication. Stop the service with Ctrl+C.

## Compatibility settings

The launcher sets a 300-second parent/child handshake limit in the verified
wrapper, starts Node with `--jitless`, and sets `VSCODE_CLI=1` so Code can use
the existing shell environment. The guest system Node installation stays
intact. These variables also reach child processes, including the integrated
terminal. Use a separate Trames terminal for Node workloads that need JIT.

Initial settings in `~/.local/share/trames-code-server` turn off AI features,
automatic extension updates, telemetry and shell integration. Existing settings
are preserved. The launcher lives in `/usr/local/bin/code-server` and the package
in `/opt/trames-code-server`.

On Moto X40, the unmodified package timed out during startup. Extending only
the handshake reached the workbench but left the file tree and terminal
unresponsive. With the combined settings we saved a marker in a Python file
and read it back using the integrated shell. Allow several minutes for
startup, file enumeration and the first terminal. The login page alone does
not confirm editor readiness.
