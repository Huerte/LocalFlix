# Security

## Supported versions

I only fix the latest release.

## What to know before you run it

LocalFlix has no login. Anyone who can reach the port can browse and play your library. It is made for a trusted home network.

- Do not forward the port on your router and do not expose it to the internet. The Windows firewall rules LocalFlix adds (`LocalFlix 8080` and `LocalFlix discovery`) are for any network profile. Remove them in Windows Defender Firewall if you stop using LocalFlix.
- Do not run it on a public or shared Wi-Fi.
- Other devices cannot change the folder settings or posters unless you turn on **Other devices can change posters** (Windows app) or **Let them change posters** (phone app). Both are off by default. Leave them off unless you need it.
- With the Python server, `--local-only` limits access to the PC itself, and `--remote-admin` lets other devices change settings. Leave that off unless you need it.
- LocalFlix only reads your movie files. It never moves, renames or deletes them. Your settings are kept in `%APPDATA%\LocalFlix` (Windows). The installer is not code-signed, so download it only from the [releases page](https://github.com/Huerte/LocalFlix/releases).

## Reporting a vulnerability

Please do not open a public issue. Use "Report a vulnerability" in the Security tab of the GitHub repository. If that is not available, message me, [@Huerte](https://github.com/Huerte), on GitHub.

Include what you found, how to reproduce it, and the version (shown in Settings, in the About group, or in the startup banner of the Python server). I will try to answer within a week.
