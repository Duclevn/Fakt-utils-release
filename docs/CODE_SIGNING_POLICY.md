# Code signing policy

Free code signing provided by [SignPath.io](https://about.signpath.io), certificate by [SignPath Foundation](https://signpath.org).

Once signing is in place, the Windows files `Fakt-utils.exe` and `Fakt-utils-<version>-windows-x64-setup.exe` are signed. GitHub Actions builds them from the release tag of this repository ([release workflow](../.github/workflows/release.yml)), and a maintainer approves each signing request. Releases up to 2.4.5 are not signed. [Verify a download](../README.md#verify-a-download) with its SHA-256 file and build provenance attestation either way.

## Team roles

- Committers and reviewers: [Duclevn](https://github.com/Duclevn)
- Approvers: [Duclevn](https://github.com/Duclevn)

## Privacy policy

This program will not transfer any information to other networked systems unless specifically requested by the user or the person installing or operating it.

Fakt-utils uses the network only when you start a Peppol lookup, a Peppol Directory search or Check for updates. [Privacy and local storage](guide/privacy.md) describes exactly what each one sends.
