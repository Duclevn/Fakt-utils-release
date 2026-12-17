# Code signing policy

GitHub releases contain the universal JAR and its SHA-256 file. GitHub Actions builds them from the release tag of this repository ([release workflow](../.github/workflows/release.yml)) and attests them. [Verify a download](../README.md#verify-a-download) with its SHA-256 file and build provenance attestation.

On Windows, Fakt-utils is installed from Microsoft Store, directly or with winget, and Microsoft signs that package. GitHub releases publish no Windows executable. The Windows installers of earlier releases are not signed.

## Team roles

- Committers and reviewers: [Duclevn](https://github.com/Duclevn)
- Approvers: [Duclevn](https://github.com/Duclevn)

## Privacy policy

This program will not transfer any information to other networked systems unless specifically requested by the user or the person installing or operating it.

Fakt-utils uses the network only when you start a Peppol lookup, a Peppol Directory search or Check for updates. [Privacy and local storage](guide/privacy.md) describes exactly what each one sends.
