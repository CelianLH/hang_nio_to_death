# NIO 3D car model — Unity as a Library

## Target engine

This wrapper project is saved with Unity 2022.3.62f2. The official NIO bundle may report a different editor version (for example 2022.1.20f1c1); match the editor to the bundle before exporting or loading it.

## Project setup

1. Open this wrapper with Unity 2022.3.62f2 (or use the matching editor required by your official NIO bundle).
2. Add the scene `Assets/Scenes/Main.unity` to Build Settings.
3. `CarModelBridge` is created automatically by `[RuntimeInitializeOnLoadMethod]`; no manual scene object is required.
4. Switch platform to Android.
5. In Player Settings:
   - Scripting backend: IL2CPP
   - Target architectures: ARM64
   - Package name: `com.shuto.happyvalley.niopowerswapassist`
6. Export as Android Library (`Build Settings > Export Project`, then use the generated `unityLibrary` module/AAR).

## Runtime data

Kotlin writes the downloaded official bundle to:

```text
Application.persistentDataPath/car_model.ab
```

Unity loads it with `AssetBundle.LoadFromFile`; it does not embed the model.

State messages are JSON:

```json
{"doorLF":false,"doorRF":false,"doorLB":false,"doorRB":false,
 "winLF":false,"winRF":false,"winLB":false,"winRB":false,
 "trunk":false,"frunk":false}
```

Kotlin calls:

```text
UnityPlayer.UnitySendMessage("CarModelBridge", "OnMessage", json)
```

## Missing official MonoBehaviours

The bundle may reference NIO's own scripts. Unity logs missing-script warnings, but meshes, transforms, AnimationClips, and Camera remain loadable. `CarModelBridge` reproduces the door/window/frunk/trunk motion itself, so the official scripts are not required for rendering.

## Licensing

Non-commercial personal use only. The Unity runtime is proprietary; NIO's model/assets remain NIO's property. Do not redistribute the bundle or the exported model.
