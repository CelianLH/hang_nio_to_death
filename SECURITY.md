# Security policy

This repository is a community client. It is not affiliated with NIO or ONVO.

## Do not commit or upload

- NIO access tokens, refresh tokens, cookies, phone numbers, or account data
- NIO vehicle IDs, device IDs, user IDs, E2EE identity material, or PINs
- API keys, service control keys, or release keystores
- `client.p12` / other client certificates and private keys
- `local.properties`, `.env*`, generated APKs/AABs, or build caches
- Official Unity player exports, NIO 3D model bundles, or other proprietary runtime artifacts

These items are ignored by the repository, but ignore rules are not a substitute for checking before `git add`.

## Build-time configuration

Sensitive build settings are injected through environment variables or an ignored `local.properties` file:

- `NIO_APP_SECRET`
- `NIO_CLIENT_CERT_PASSWORD`
- `NIO_E2EE_IDENTITY_ID`
- `NIO_E2EE_IDENTITY_DIGEST`
- `NIO_E2EE_IDENTITY_KEY`

If a certificate is needed, place your own file at `app/src/main/assets/client.p12`; it is ignored.

## Runtime security notes

- Direct mTLS client code may accept certificates without hostname verification for compatibility. Prefer a self-hosted service when possible, and only enable insecure server certificates for a service you fully trust.
- Login/vehicle APIs may return upstream error details. The client displays user-facing summaries; logs can still contain sensitive metadata and should not be shared publicly.
- Remote control, battery-swap order, route sending, and check-in actions require explicit user confirmation and are not automatically retried.
- The public Unity fallback cannot render the 3D car model; 2D mode remains available.

## Reporting

Please use the repository's private security reporting channel for vulnerabilities. Do not include live credentials, tokens, or personal vehicle data in an issue or screenshot.
