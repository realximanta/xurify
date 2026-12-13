# Xurify for Windows (development)
Native WPF, C#, .NET 10, x64. Same seven-bar mark and personal Drive model as Android. No backend, catalogue, analytics or cross-device sync.

From windows/ on Windows with .NET SDK 10.0.405:
    dotnet restore Xurify.Windows.slnx --locked-mode
    dotnet build Xurify.Windows.slnx -c Release --no-restore
    dotnet run --project src/Xurify.Desktop
Synthetic builds deliberately reject live OAuth. For approved local development only, place OAuthConfig JSON (ClientId, ClientSecret) in ignored src/Xurify.Desktop/oauth.generated.json. Never commit it or include it in logs/artifacts. For release use owner-approved workflow and public CER as described in packaging/README.md. No signing is authorized by this document.

See docs/STATUS.md and docs/RELEASE.md for verification gates. Windows 10 build 19045 is the intended target, not independently validated support. Do not install/distribute until reviewed.
