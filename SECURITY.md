# Security policy

## Reporting a problem

Use GitHub's private reporting: **Security > Report a vulnerability** on this repository. Please do not open a
public issue for a security problem. You can expect a first answer within a week.

## What counts

Scanly keeps documents on the device and has one network feature, the updater. Reports that matter most:

- the updater installing something it should refuse (wrong signature, wrong package, tampered patch or APK);
- a way to read or write documents without the app lock;
- the app sending document data anywhere.

## Updates

Only the latest stable release and the latest test build get fixes. The updater checks the package name and the
version code of what it downloads, and Android refuses an update signed with a different key. A delta patch is
checked against the SHA-256 of the installed APK and of the APK it builds, and any failure falls back to the full APK.
