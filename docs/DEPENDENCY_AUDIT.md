# Dependency audit

The scheduled and pull-request dependency audit produces dependency trees, a
CycloneDX SBOM, license evidence, and a vulnerability report. The report compares
every Maven library of the SBOM with [osv.dev](https://osv.dev), which receives only
public library names and versions. The workflow fails on an unaccepted vulnerability
rated high or critical, or without a rating, and uploads the reports even then.

## Distribution notices

[LICENSE](../LICENSE) and [NOTICE](../NOTICE) cover Fakt-utils. Dependencies keep their own terms. After a dependency change, run `.\mvnw.cmd compile` followed by `powershell -ExecutionPolicy Bypass -File tools\legal\generate-third-party-notices.ps1` on Windows. Review [the generated notices](../legal/THIRD-PARTY-NOTICES.txt) before packaging. Resolve any unmapped license before distribution. The audit reports are separate from the notices shipped to users.

## Accepted vulnerabilities

The checked-in [list](../.github/osv-accepted.txt) is intentionally empty. Add an
id only after the exact component and version have been reviewed and an upgrade or
compensating control has been considered. Record the reason, owner and review date
on the same line.
