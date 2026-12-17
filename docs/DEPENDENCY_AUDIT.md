# Dependency audit

The scheduled and pull-request dependency audit produces dependency trees, a
CycloneDX SBOM, license evidence, and an OWASP Dependency-Check report. The
workflow fails on an unsuppressed CVSS score of 7.0 or higher and uploads the
reports even when the vulnerability step fails.

## Distribution notices

[LICENSE](../LICENSE) and [NOTICE](../NOTICE) cover Fakt-utils. Dependencies keep their own terms. After a dependency change, run `.\mvnw.cmd compile` followed by `powershell -ExecutionPolicy Bypass -File tools\legal\generate-third-party-notices.ps1` on Windows. Review [the generated notices](../legal/THIRD-PARTY-NOTICES.txt) before packaging. Resolve any unmapped license before distribution. The audit reports are separate from the notices shipped to users.

## Suppressions

The checked-in [suppression file](../.github/dependency-check-suppressions.xml)
is intentionally empty. A suppression is acceptable only after the exact
component and version have been reviewed, an upgrade or compensating control
has been considered, and the pull request records the CVE, rationale, owner,
and a review/expiry date. Suppressions must be narrowly scoped to the exact
dependency and CVE; broad package or version suppressions are not permitted.
