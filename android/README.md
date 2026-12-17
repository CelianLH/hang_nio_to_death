# NIO Power Swap Assist — Android

A community Android client for NIO / ONVO vehicles, built with Jetpack Compose. It supports vehicle status and controls, battery-swap stations, charging/trip insights, route planning, widgets, and an optional Unity 3D garage.

> This project is not affiliated with NIO or ONVO. Remote vehicle controls, battery-swap orders, and route sending require explicit confirmation from the user.

## Requirements

- JDK 17 or 21
- Android SDK (compileSdk 36, build-tools 36.1.0)
- Gradle wrapper included in this directory

## Data sources

The app supports three mutually exclusive data sources, selectable in **Settings**:

1. **本机直连 / Local direct** — SMS login is performed on the device, then vehicle data is read directly.
2. **自托管服务 / Self-hosted service** — Connects to a service you deploy and operate. The app keeps only the service keys locally.
3. **手动凭据 / Manual credentials** — Advanced mode for using existing NIO access credentials.

All saved credentials are encrypted with Android Keystore where supported. No account credentials are stored in this repository.

## Build

```bash
cd android
export ANDROID_HOME="$HOME/Library/Android/sdk"
./gradlew :app:testFossDebugUnitTest :app:lintFossDebug :app:assembleFossDebug :app:assembleFossRelease
```

Flavors:

- `foss` — MapLibre with raster map tiles; no commercial map key is required.
- `amap` — AMap integration slot; supply `AMAP_API_KEY` if you have your own key.

## Optional private configuration

The public repository intentionally does not contain personal credentials or third-party proprietary runtime artifacts. For full direct/3D functionality, create an ignored `local.properties` file (or provide environment variables) in this directory:

```properties
NIO_APP_SECRET=your-own-app-secret
NIO_CLIENT_CERT_PASSWORD=your-certificate-password
NIO_E2EE_IDENTITY_ID=your-own-e2ee-identity-id
NIO_E2EE_IDENTITY_DIGEST=your-own-e2ee-identity-digest
NIO_E2EE_IDENTITY_KEY=your-own-e2ee-identity-key
```

These values are injected into `BuildConfig` at build time and are never written to source control. See [SECURITY.md](../SECURITY.md) for the full policy.

If your build requires mTLS client authentication, place your own PKCS#12 client certificate at:

```text
app/src/main/assets/client.p12
```

The file is ignored and must never be committed. Without it, camera/live-video and mTLS control features are unavailable, while the rest of the app remains usable where configuration permits.

### Optional Unity 3D module

The official Unity player/export is not redistributed. The repository includes a compile-time fallback (`unity-stub/`) so CI and fresh clones can build and run the 2D UI. The vehicle card automatically falls back to the 2D render when the Unity runtime is absent.

To enable 3D locally, add your own exported module at the path below; the Gradle build automatically prefers it over the fallback:

```text
unity-model/Builds/AndroidLibrary/unityLibrary/
```

Keep that directory and `unity-model/Library/`, `Logs/`, and other generated files out of git. The Unity build is for personal/non-commercial use only and is subject to its own license.

## Tests

```bash
./gradlew :app:testFossDebugUnitTest
./gradlew :app:lintFossDebug
./gradlew :app:compileAmapDebugKotlin
```

Test vectors use synthetic signing material only. No real account or app credentials are required for unit tests.

## API documentation

See [docs/ANDROID_API.md](../docs/ANDROID_API.md) for the complete endpoint inventory, authentication conventions, and data-source behavior.

## Privacy and safety

- Tokens, API keys, vehicle/device identifiers, certificates, E2EE identity material, and generated APKs are not committed.
- The app contains no automatic retry for vehicle-control write requests.
- Camera/live-video and remote-control features require the private mTLS certificate and/or private configuration described above.
- For a public deployment, prefer the self-hosted service mode and keep the service credentials on the server.
