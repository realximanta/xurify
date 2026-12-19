# Xurify for Windows

A native WPF music player for your Google Drive and local files. It uses the same seven-bar Xurify mark and lime accent as Android. No backend, shared catalogue, analytics or cross-device sync.

**Development build.** [Build status](docs/STATUS.md) distinguishes tested app behavior from a signed installer. The target is Windows 10 22H2 x64 (build 19045); support on a physical PC still needs owner verification.

## Build from source

On Windows, open PowerShell in the `windows` directory with .NET SDK **10.0.405**:

```powershell
dotnet restore Xurify.Windows.slnx --locked-mode
dotnet build Xurify.Windows.slnx -c Release --no-restore
dotnet run --project src/Xurify.Desktop
```

The default build uses synthetic OAuth configuration and deliberately rejects live sign-in. For approved local development only, place OAuth config JSON (`ClientId`, `ClientSecret`) at the ignored `src/Xurify.Desktop/oauth.generated.json` path. Keep it out of Git, logs, and artifacts. No configuration is needed to try local music.

[Windows test checklist](docs/TESTING.md) · [Installer and signing guide](docs/RELEASE.md)

A green Windows CI run produces evidence, not a signed download. The universal installer lists public Windows releases; it cannot find an internal artifact. Do not install or distribute a signed candidate until its provenance and signature are verified.
