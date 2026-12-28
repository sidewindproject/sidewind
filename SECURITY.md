# Security policy

## Reporting a vulnerability

Please **don't** open a public issue for a security problem.

Report it privately through GitHub instead:
[Security > Report a vulnerability](https://github.com/sidewindproject/sidewind/security/advisories/new).
Only the maintainers can see the report.

Please include:

- what the problem is and what an attacker could do with it
- the Sidewind version, Android version and device
- steps to reproduce it, or a proof of concept

Sidewind is run by volunteers and has no bug bounty. We aim to:

- acknowledge a report within 7 days
- tell you whether we can reproduce it, and our plan, within 14 days
- release a fix, and then publish an advisory crediting you (unless you'd
  rather stay anonymous)

Please give us 90 days, or until a fix is released if sooner, before
disclosing it publicly. If a problem is being actively exploited, say so and
we'll move faster.

## Supported versions

Only the latest release gets security fixes. Please update before reporting.

## Scope

In scope:

- Code in this repository that isn't in NewPipe, such as the SponsorBlock
  integration (fetching and parsing segments, settings, the custom server
  option) and Sidewind's other features
- How Sidewind is built, signed and released, including the GitHub Actions
  workflows
- Anything that makes Sidewind send data it shouldn't, or to somewhere it
  shouldn't

Report these upstream instead, since they're fixed there and reach Sidewind
with the next NewPipe release:

- Problems that also affect NewPipe:
  [NewPipe's security policy](https://github.com/TeamNewPipe/NewPipe/security)
- Problems in the extractor:
  [NewPipeExtractor](https://github.com/TeamNewPipe/NewPipeExtractor/security)
- Problems in the SponsorBlock server itself:
  [SponsorBlock](https://github.com/ajayyy/SponsorBlockServer)

If you're unsure, report it here and we'll pass it on.

## How releases are protected

- Release APKs are signed offline. The signing key is never stored on GitHub
  or in CI, so a compromised GitHub account or workflow can't publish a
  signed update.
- The signing certificate's fingerprint is published in the
  [README](README.md#verifying-a-download). Android refuses updates signed
  with any other key.
- The signing script refuses an APK that differs from the one CI built.
- Each release lists the APK's SHA-256 checksum.
- GitHub Actions are pinned to exact commits, and workflows get no write
  access unless they need it.
- Changes reach `main` only through pull requests that pass CI.
- NewPipe releases come in the same way, as a pull request a maintainer
  reviews. It lists any new or changed upstream workflow, so none starts
  running here unnoticed.
