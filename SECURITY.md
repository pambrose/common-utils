# Security Policy

## Supported versions

Security fixes are made on the latest release line, the current major version, and ship in its next release; earlier
releases are not patched. A minor release stays binary compatible with the one before it, so upgrading to the latest
release is how to get a fix.

| Version                                                                   | Supported |
|---------------------------------------------------------------------------|-----------|
| The [latest release](https://github.com/pambrose/common-utils/releases)   | Yes       |
| Earlier releases                                                          | No        |

All modules, `common-utils-bom` included, are released together at one version, so the latest version of every
module is the same.

## Reporting a vulnerability

Please do not report a vulnerability in a public issue, discussion or pull request. Report it privately through
GitHub's private vulnerability reporting instead: on the repository's **Security** tab, choose **Report a
vulnerability**, or open <https://github.com/pambrose/common-utils/security/advisories/new>.

A useful report says:

- which module and version are affected;
- what an attacker controls, and what they gain;
- how to reproduce it, ideally with a small program or test;
- any fix you have in mind.

Only you and the maintainers can see the report. Reports are handled on a best-effort basis, and the discussion
happens in the private advisory. When a fix is released, the advisory is published, crediting you unless you would
rather not be named.

## Scope

common-utils is a library, so a report is in scope when input that an attacker can influence, passed through the API
the way an application plausibly would, can cause harm, or when a default, the shape of an API or the documentation
leads applications into insecure use.

Out of scope:

- **Running scripts.** The script-utils modules evaluate the script text they are given, with the host's full
  privileges; that is code execution by design, and they are not sandboxes. Their READMEs say so.
- **Vulnerabilities in dependencies** belong with the project that has them. Do report one here, though, if a
  common-utils release brings a vulnerable version of a dependency into your build.
