# Private setup guide

The public Android source is intentionally limited to distributable code and assets. A few proprietary or account-specific files are **not** committed. Put them in the paths below only on your own machine or in a private fork; never add them to this public repository.

## 1. Enable 3D vehicle rendering

The official Unity player export is not redistributed. The public build uses `android/unity-stub` and automatically falls back to the 2D vehicle card. To enable 3D:

1. Export your private Unity project as an Android library.
2. Place the generated module at:

   ```text
   android/unity-model/Builds/AndroidLibrary/unityLibrary/
   ```

3. Keep the same relative path as the Gradle build expects. The build automatically prefers this real module over `unity-stub`.
4. Do **not** commit `Builds/`, `Library/`, `Logs/`, `UserSettings/`, or generated APKs. They are ignored by `android/.gitignore`.

The wrapper Unity project source (assets/scripts/scenes) is under `android/unity-model/Assets` and is for private reconstruction only. Its Unity README contains the license and runtime requirements.

## 2. Enable direct NIO login and vehicle control

Create `android/local.properties` (or set environment variables) with your own values:

```properties
NIO_APP_SECRET=your-own-app-secret
NIO_CLIENT_CERT_PASSWORD=your-certificate-password
```

For mTLS control/vehicle camera access, place your own PKCS#12 client certificate at:

```text
android/app/src/main/assets/client.p12
```

The certificate path and password are intentionally not included in the public tree. Without them, direct login/control/camera features cannot be used, but a correctly configured self-hosted service mode remains available.

## 3. Enable remote live video

Remote live video additionally needs per-install E2EE identity values. Set these in the same ignored `local.properties` or environment:

```properties
NIO_E2EE_IDENTITY_ID=your-own-e2ee-identity-id
NIO_E2EE_IDENTITY_DIGEST=your-own-e2ee-identity-digest
NIO_E2EE_IDENTITY_KEY=your-own-e2ee-identity-key
```

## 4. Server deployment

Self-hosted mode needs the service described in [docs/ANDROID_API.md](docs/ANDROID_API.md). Enter its URL and service keys in Settings. The service holds the NIO account credentials; the Android app stores only encrypted connection keys.

## 5. What must not be added

- `client.p12`, private keys, release keystores, or `local.properties`
- NIO app secret, E2EE identity material, tokens, API keys, phone numbers
- Real device IDs, vehicle IDs, user IDs, or account data
- Generated APKs/AABs, `android/artifacts/`, `app/build/`, Unity `Builds/` or `Library/`
- Official Unity runtime exports and NIO 3D model bundles

See [SECURITY.md](SECURITY.md) for the full security policy and [android/README.md](android/README.md) for build commands.
