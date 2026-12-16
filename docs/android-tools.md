# OpenCode Infinite Tools (arm64)

This sideload build uses com.oc.inf and target SDK 28 for executable files
inside private storage. It has separate settings and data from Infinite.
Only approve shell commands you trust. The shell has the app's file access.

In an OpenCode session with the Bash tool enabled, ask it to run:

```sh
command -v bash pkg python3
pkg selftest
pkg update && pkg install git nodejs
git --version && node --version
```

Install Rust separately with `pkg install rust`. Use `pkg search godot`
to check availability. Shizuku requires its own service and integration.
Blender 4.5 is not a pkg package here: `blender-install` downloads a prepared
payload from the `blender-runtime` release; see [`BLENDER.md`](BLENDER.md).
The embedded Python is a fallback. A pkg-installed interpreter takes priority.
Connection > Copy diagnostics includes startup checks for Python and pkg.
The offline pkg test does not verify network downloads or package execution.

The build takes the bootstrap, agy-box and repository configuration from
[Yhoanes/opencode-android](https://github.com/Yhoanes/opencode-android/tree/1f8e3b55d75aaab28d03b175c9e8a53e19f4f598/env).
The pkg implementation is a subset of Termux operations. Avoid mixing
package managers in this prefix.
