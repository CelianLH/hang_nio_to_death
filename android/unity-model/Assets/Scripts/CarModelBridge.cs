using System;
using System.Collections;
using System.Collections.Generic;
using System.IO;
using UnityEngine;
using UnityEngine.SceneManagement;

/// <summary>
/// Minimal UaaL-side loader. The Android app downloads the official UnityFS
/// bundle and writes it to Application.persistentDataPath/car_model.ab. This
/// component loads that bundle, keeps the official nodes, and exposes a small
/// state API for doors/windows/frunk/trunk.
/// </summary>
public sealed class CarModelBridge : MonoBehaviour
{
    public static CarModelBridge Instance { get; private set; }

    private AssetBundle bundle;
    private readonly List<AssetBundle> dependencyBundles = new List<AssetBundle>();
    private Material officialPaint;
    private Material officialChrome;
    private Material officialGlassFront;
    private Material officialGlassRear;
    private Material officialBlack;
    private Material officialLamp;
    private readonly Dictionary<string, Transform> nodes = new Dictionary<string, Transform>();
    private readonly Dictionary<string, Quaternion> closedRotations = new Dictionary<string, Quaternion>();
    private readonly Dictionary<string, Vector3> closedPositions = new Dictionary<string, Vector3>();
    private readonly Dictionary<string, Quaternion> targetRotations = new Dictionary<string, Quaternion>();
    private readonly Dictionary<string, Vector3> targetPositions = new Dictionary<string, Vector3>();
    private Camera carCamera;
    private string pendingState;
    private Vector3 cameraTarget;
    private float cameraDistance = 8f;
    private float cameraYaw;
    private float cameraPitch = 18f;
    private bool cameraReady;
    private float lastPinch = -1f;

    [Serializable]
    private sealed class VehicleState
    {
        public bool doorLF, doorRF, doorLB, doorRB;
        public bool winLF, winRF, winLB, winRB;
        public bool trunk, frunk;
    }

    [RuntimeInitializeOnLoadMethod(RuntimeInitializeLoadType.BeforeSceneLoad)]
    private static void Bootstrap()
    {
        if (Instance != null) return;
        var go = new GameObject("CarModelBridge");
        go.AddComponent<CarModelBridge>();
    }

    private void Awake()
    {
        if (Instance != null && Instance != this)
        {
            Destroy(gameObject);
            return;
        }
        Instance = this;
        DontDestroyOnLoad(gameObject);
    }

    private void Start()
    {
        string path = Path.Combine(Application.persistentDataPath, "car_model.ab");
        if (File.Exists(path)) LoadBundle(path);
    }

    public void LoadBundle(string path)
    {
        try
        {
            if (bundle != null) bundle.Unload(true);
            bundle = AssetBundle.LoadFromFile(path);
            if (bundle == null)
            {
                Report("load_failed", "AssetBundle.LoadFromFile returned null");
                return;
            }

            LoadDependencyBundles();

            // Prefer the serialized scene if present. Missing official
            // MonoBehaviours are tolerated: meshes/transforms still load.
            string[] assetNames = bundle.GetAllAssetNames();
            Report("assets", $"count={assetNames.Length} first=" + string.Join("|", assetNames, 0, Mathf.Min(assetNames.Length, 8)));
            string[] scenes = bundle.GetAllScenePaths();
            if (scenes.Length > 0)
            {
                // Streamed scene bundles cannot use LoadAllAssets; wait for the
                // async scene load before collecting the official nodes.
                StartCoroutine(LoadSceneRoutine(scenes[0]));
                return;
            }

            foreach (GameObject prefab in bundle.LoadAllAssets<GameObject>())
            {
                Instantiate(prefab);
            }
            CollectNodes();
            SetupCamera();
            Report("loaded", $"nodes={nodes.Count}");
        }
        catch (Exception e)
        {
            Report("load_error", e.ToString());
        }
    }

    private void LoadDependencyBundles()
    {
        dependencyBundles.Clear();
        string dir = Path.Combine(Application.persistentDataPath, "bundles");
        if (!Directory.Exists(dir)) return;
        foreach (string path in Directory.GetFiles(dir, "*.ab"))
        {
            if (Path.GetFileName(path) == "mainscene.ab") continue;
            try
            {
                AssetBundle ab = AssetBundle.LoadFromFile(path);
                if (ab != null) dependencyBundles.Add(ab);
            }
            catch (Exception e) { Report("dependency_error", Path.GetFileName(path) + " " + e.Message); }
        }
        officialPaint = FindMaterial("ext_body_carpaint.mat");
        officialChrome = FindMaterial("ext_body_chrome.mat");
        officialGlassFront = FindMaterial("ext_glass_front_front.mat");
        officialGlassRear = FindMaterial("ext_glass_rear_back.mat");
        officialBlack = FindMaterial("ext_body_black.mat");
        officialLamp = FindMaterial("lamp_glass.mat");
        Report("materials", $"bundles={dependencyBundles.Count} paint={officialPaint != null} chrome={officialChrome != null} glass={officialGlassFront != null} black={officialBlack != null}");
    }

    private Material FindMaterial(string fileName)
    {
        foreach (AssetBundle ab in dependencyBundles)
        {
            try
            {
                foreach (string assetName in ab.GetAllAssetNames())
                {
                    if (assetName.EndsWith(fileName, StringComparison.OrdinalIgnoreCase))
                        return ab.LoadAsset<Material>(assetName);
                }
            }
            catch (Exception) { }
        }
        return null;
    }

    private IEnumerator LoadSceneRoutine(string scenePath)
    {
        AsyncOperation op = SceneManager.LoadSceneAsync(scenePath, LoadSceneMode.Single);
        while (op != null && !op.isDone) yield return null;
        yield return null;
        CollectNodes();
        SetupCamera();
        Report("loaded", $"nodes={nodes.Count}");
    }

    private void ApplyCarMaterials(Transform carRoot, Renderer[] renderers)
    {
        Material paint = officialPaint;
        if (paint != null)
        {
            Color silver = new Color(0.62f, 0.63f, 0.65f, 1f);
            if (paint.HasProperty("_BaseColor")) paint.SetColor("_BaseColor", silver);
            if (paint.HasProperty("_Color")) paint.SetColor("_Color", silver);
            if (paint.HasProperty("_ReflMapCustom")) paint.SetTexture("_ReflMapCustom", null);
            if (paint.HasProperty("_BumpMap")) paint.SetTexture("_BumpMap", null);
            paint.DisableKeyword("IBL");
            paint.DisableKeyword("CLEAR_COAT");
            paint.DisableKeyword("GSAA");
            paint.DisableKeyword("EMISSION");
            foreach (string debugKeyword in new[] { "DEBUG_NORMAL", "DEBUG_COLOR", "DEBUG_PBR", "DEBUG_GSAA", "DEBUG_IBL_DIFFUSE", "DEBUG_IBL_SPECULAR" })
            {
                Shader.DisableKeyword(debugKeyword);
                paint.DisableKeyword(debugKeyword);
            }
        }
        foreach (Material m in Resources.FindObjectsOfTypeAll<Material>())
        {
            if (m != null && m.name == "Ext_Body_Carpaint") { paint = m; break; }
        }
        Report("carpaint", paint != null ? (paint.shader != null ? paint.shader.name + " supported=" + paint.shader.isSupported : "null shader") : "material not found");
        if (paint != null)
        {
            foreach (Renderer rr in FindObjectsOfType<Renderer>(true))
            {
                if (rr == null) continue;
                string rn = rr.name.ToLowerInvariant();
                Material chosen = null;
                if (rn.Contains("carpaint") || rn.Contains("body_top")) chosen = paint;
                else if (rn.Contains("body_chrome") || rn.Contains("chrome")) chosen = officialChrome;
                else if (rn.Contains("glass") || rn.Contains("skylight")) chosen = rn.Contains("rear") ? officialGlassRear : officialGlassFront;
                else if (rn.Contains("body_black") || rn.Contains("plastic")) chosen = officialBlack;
                else if (rn.Contains("lamp") || rn.Contains("light")) chosen = officialLamp;
                if (chosen != null) rr.sharedMaterials = new[] { chosen };
            }
        }
        Shader standard = Shader.Find("Standard");
        Report("shader", standard != null ? standard.name : "Standard missing");
        if (standard == null) standard = Shader.Find("Legacy Shaders/Diffuse");
        if (standard == null) return;
        foreach (Renderer r in FindObjectsOfType<Renderer>(true))
        {
            if (r == null) continue;
            bool underCar = false;
            foreach (Transform root in FindObjectsOfType<Transform>(true))
            {
                if ((root.name == "ET5T_2025" || root.name == "ET5T_2025ExtraConfig")
                    && r.transform.IsChildOf(root)) { underCar = true; break; }
            }
            string n = r.gameObject.name.ToLowerInvariant();
            bool environment = n.Contains("wall") || n.Contains("floor") || n.Contains("shadow") ||
                n.Contains("collision") || n.Contains("parkline") || n.Contains("fx") ||
                n.Contains("sun") || n.Contains("cloud") || n.Contains("swap") ||
                n.Contains("rack") || n.Contains("pplane") || n.Contains("car_cube") ||
                n.Contains("air") || n.Contains("sky") || n.Contains("scene");
            if (!underCar || environment)
            {
                r.enabled = false;
                continue;
            }
            Color color = new Color(0.56f, 0.57f, 0.59f, 1f);
            float metallic = 0.25f, smoothness = 0.35f;
            bool glass = n.Contains("glass") || n.Contains("skylight");
            if (glass) { color = new Color(0.10f, 0.16f, 0.22f, 0.45f); metallic = 0.1f; smoothness = 0.9f; }
            else if (n.Contains("wheel") || n.Contains("tyre") || n.Contains("tire")) { color = new Color(0.06f, 0.07f, 0.08f, 1f); smoothness = 0.25f; }
            else if (n.Contains("light") || n.Contains("lamp")) { color = Color.white; metallic = 0.1f; smoothness = 0.85f; }
            else if (n.Contains("chrome") || n.Contains("metal")) { color = new Color(0.75f, 0.80f, 0.86f, 1f); metallic = 0.9f; smoothness = 0.9f; }
            else if (n.Contains("leather") || n.Contains("cloth") || n.Contains("carpet")) { color = new Color(0.10f, 0.11f, 0.13f, 1f); metallic = 0f; smoothness = 0.2f; }
            // Preserve the official materials when their shaders survived the
            // bundle; fall back to a plain Standard material only for
            // unsupported/missing official shaders.
            bool needsFallback = true; // official CarRP requires the official CarRP render pipeline
            if (!needsFallback)
            {
                foreach (Material m in r.sharedMaterials)
                {
                    if (m == null || m.shader == null || !m.shader.isSupported ||
                        m.shader.name == "Hidden/InternalErrorShader")
                    {
                        needsFallback = true;
                        break;
                    }
                }
            }
            if (needsFallback)
            {
                var mat = new Material(standard);
                Texture mainTex = null;
                Texture bumpTex = null;
                if (r.sharedMaterials != null && r.sharedMaterials.Length > 0 && r.sharedMaterials[0] != null)
                {
                    Material orig = r.sharedMaterials[0];
                    if (orig.HasProperty("_MainTex")) mainTex = orig.GetTexture("_MainTex");
                    if (mainTex == null && orig.HasProperty("_BaseMap")) mainTex = orig.GetTexture("_BaseMap");
                    if (mainTex == null && orig.HasProperty("_BaseColorMap")) mainTex = orig.GetTexture("_BaseColorMap");
                    if (orig.HasProperty("_BumpMap")) bumpTex = orig.GetTexture("_BumpMap");
                }
                mat.color = color;
                if (mainTex != null) mat.SetTexture("_MainTex", mainTex);
                if (bumpTex != null) mat.SetTexture("_BumpMap", bumpTex);
                mat.SetFloat("_Metallic", metallic);
                mat.SetFloat("_Glossiness", smoothness);
                if (glass)
                {
                    mat.SetFloat("_Mode", 3f);
                    mat.SetInt("_SrcBlend", (int)UnityEngine.Rendering.BlendMode.SrcAlpha);
                    mat.SetInt("_DstBlend", (int)UnityEngine.Rendering.BlendMode.OneMinusSrcAlpha);
                    mat.SetInt("_ZWrite", 0);
                    mat.DisableKeyword("_ALPHATEST_ON");
                    mat.EnableKeyword("_ALPHABLEND_ON");
                    mat.DisableKeyword("_ALPHAPREMULTIPLY_ON");
                    mat.renderQueue = 3000;
                }
                r.sharedMaterials = new[] { mat };
            }
        }
    }

    private void CollectNodes()
    {
        nodes.Clear();
        closedRotations.Clear();
        closedPositions.Clear();
        targetRotations.Clear();
        targetPositions.Clear();
        foreach (Transform t in FindObjectsOfType<Transform>(true))
        {
            if (t == null) continue;
            string n = t.name;
            if (n.StartsWith("Ctrl_Door_") || n.StartsWith("Door_") ||
                n.StartsWith("Ctrl_Window_") || n.StartsWith("DoorGlass_") ||
                n == "Ctrl_Trunk" || n == "Trunk" ||
                n == "Ctrl_Frunk" || n == "Hood" || n == "Bonnet" ||
                n.StartsWith("Ctrl_Bonnet") || n.StartsWith("Bonnet") ||
                n.StartsWith("Ctrl_Hood"))
            {
                nodes[n] = t;
                closedRotations[n] = t.localRotation;
                closedPositions[n] = t.localPosition;
                targetRotations[n] = t.localRotation;
                targetPositions[n] = t.localPosition;
            }
        }
    }

    private void SetupCamera()
    {
        carCamera = Camera.main;
        if (carCamera == null) carCamera = FindObjectOfType<Camera>();
        if (carCamera == null)
        {
            var camGo = new GameObject("NioCarCamera");
            carCamera = camGo.AddComponent<Camera>();
        }
        foreach (Camera other in FindObjectsOfType<Camera>(true))
        {
            if (other != carCamera) other.enabled = false;
        }
        foreach (Canvas canvas in FindObjectsOfType<Canvas>(true)) canvas.gameObject.SetActive(false);
        carCamera.depth = 100;
        carCamera.cullingMask = ~0;
        carCamera.orthographic = false;
        carCamera.clearFlags = CameraClearFlags.SolidColor;
        carCamera.backgroundColor = new Color(0.03f, 0.05f, 0.08f, 1f);
        RenderSettings.ambientMode = UnityEngine.Rendering.AmbientMode.Flat;
        RenderSettings.ambientLight = new Color(0.30f, 0.32f, 0.36f, 1f);
        carCamera.fieldOfView = 32f;

        var carRoots = new List<Transform>();
        foreach (GameObject go in FindObjectsOfType<GameObject>(true))
        {
            if (go.name == "ET5T_2025" || go.name == "ET5T_2025ExtraConfig")
                carRoots.Add(go.transform);
        }
        Transform carRoot = carRoots.Count > 0 ? carRoots[0] : null;
        var rendererSet = new HashSet<Renderer>();
        foreach (Transform root in carRoots)
            foreach (Renderer rr in root.GetComponentsInChildren<Renderer>(true))
                rendererSet.Add(rr);
        Renderer[] renderers = rendererSet.Count > 0
            ? new List<Renderer>(rendererSet).ToArray()
            : FindObjectsOfType<Renderer>();
        bool hasBounds = false;
        Bounds b = new Bounds();
        foreach (Renderer r in renderers)
        {
            if (r == null || !r.enabled) continue;
            string n = r.gameObject.name.ToLowerInvariant();
            if (n.Contains("wall") || n.Contains("floor") || n.Contains("shadow") ||
                n.Contains("collision") || n.Contains("parkline") || n.Contains("sun") ||
                n.Contains("cloud") || n.Contains("fx")) continue;
            if (!hasBounds) { b = r.bounds; hasBounds = true; } else b.Encapsulate(r.bounds);
        }
        ApplyCarMaterials(carRoot, renderers);
        if (!hasBounds) { Report("camera_failed", "no car renderers"); return; }
        Vector3 c = b.center;
        float radius = Mathf.Max(b.size.x, b.size.y, b.size.z);
        cameraTarget = c;
        cameraDistance = Mathf.Max(radius * 1.55f, 2f);
        cameraYaw = 32f;
        cameraPitch = 18f;
        cameraReady = true;
        UpdateCameraTransform();
        carCamera.nearClipPlane = Mathf.Max(0.01f, radius / 100f);
        carCamera.farClipPlane = radius * 20f;

        // Official lighting scripts are missing from the bundle; keep the car
        // readable with a neutral key/rim light.
        if (FindObjectOfType<Light>() == null)
        {
            var key = new GameObject("NioCarKeyLight").AddComponent<Light>();
            key.type = LightType.Directional;
            key.intensity = 0.85f;
            key.color = new Color(1f, 0.98f, 0.95f);
            key.transform.rotation = Quaternion.Euler(35f, -35f, 0f);
            var rim = new GameObject("NioCarRimLight").AddComponent<Light>();
            rim.type = LightType.Directional;
            rim.intensity = 0.2f;
            rim.color = new Color(0.75f, 0.82f, 1f);
            rim.transform.rotation = Quaternion.Euler(15f, 145f, 0f);
        }
        Report("nodes", string.Join(",", nodes.Keys));
        Report("camera", $"center={c} size={b.size} renderers={renderers.Length}");
    }

    public void OnMessage(string json)
    {
        if (string.IsNullOrEmpty(json)) return;
        if (nodes.Count == 0)
        {
            pendingState = json;
            return;
        }
        VehicleState s = JsonUtility.FromJson<VehicleState>(json);
        if (s == null) return;
        SetDoor("Door_LF", "Ctrl_Door_LF", s.doorLF, 1.1f);
        SetDoor("Door_RF", "Ctrl_Door_RF", s.doorRF, -1.1f);
        SetDoor("Door_LB", "Ctrl_Door_LB", s.doorLB, 1.1f);
        SetDoor("Door_RB", "Ctrl_Door_RB", s.doorRB, -1.1f);
        SetWindow("DoorGlass_LF", s.winLF, -0.55f);
        SetWindow("DoorGlass_RF", s.winRF, -0.55f);
        SetWindow("DoorGlass_LB", s.winLB, -0.55f);
        SetWindow("DoorGlass_RB", s.winRB, -0.55f);
        SetHinge("Ctrl_Trunk", s.trunk, -0.8f);
        foreach (string frunkName in new[] { "Hood", "Bonnet", "Ctrl_Bonnet_HydraulicRod_L", "Ctrl_Bonnet_HydraulicRod_R" })
        {
            SetHinge(frunkName, s.frunk, 0.7f);
        }
    }

    private void SetDoor(string meshName, string ctrlName, bool open, float angle)
    {
        SetHinge(meshName, open, angle);
        SetHinge(ctrlName, open, angle);
    }

    private void SetWindow(string name, bool open, float offset)
    {
        if (!nodes.TryGetValue(name, out Transform t) || !closedPositions.TryGetValue(name, out Vector3 closed)) return;
        targetPositions[name] = closed + new Vector3(0f, open ? offset : 0f, 0f);
    }

    private void SetHinge(string name, bool open, float angle)
    {
        if (!nodes.TryGetValue(name, out Transform t) || !closedRotations.TryGetValue(name, out Quaternion closed)) return;
        targetRotations[name] = closed * Quaternion.Euler(0f, open ? angle * Mathf.Rad2Deg : 0f, 0f);
    }

    private void UpdateCameraTransform()
    {
        if (!cameraReady || carCamera == null) return;
        Quaternion rotation = Quaternion.Euler(cameraPitch, cameraYaw, 0f);
        Vector3 offset = rotation * new Vector3(0f, 0f, -cameraDistance);
        carCamera.transform.position = cameraTarget + offset;
        carCamera.transform.LookAt(cameraTarget);
    }

    private void Update()
    {
        if (Input.touchCount == 1)
        {
            Touch touch = Input.GetTouch(0);
            if (touch.phase == TouchPhase.Moved)
            {
                cameraYaw += touch.deltaPosition.x * 0.25f;
                cameraPitch = Mathf.Clamp(cameraPitch - touch.deltaPosition.y * 0.2f, -10f, 70f);
                UpdateCameraTransform();
            }
        }
        else if (Input.touchCount == 2)
        {
            float pinch = Vector2.Distance(Input.GetTouch(0).position, Input.GetTouch(1).position);
            if (lastPinch > 0f)
            {
                float ratio = pinch / lastPinch;
                cameraDistance = Mathf.Clamp(cameraDistance / Mathf.Max(0.5f, ratio), 2f, 30f);
                UpdateCameraTransform();
            }
            lastPinch = pinch;
        }
        else lastPinch = -1f;

        float t = Mathf.Clamp01(Time.deltaTime * 8f);
        foreach (var pair in targetRotations)
        {
            if (nodes.TryGetValue(pair.Key, out Transform tr))
                tr.localRotation = Quaternion.Slerp(tr.localRotation, pair.Value, t);
        }
        foreach (var pair in targetPositions)
        {
            if (nodes.TryGetValue(pair.Key, out Transform tr))
                tr.localPosition = Vector3.Lerp(tr.localPosition, pair.Value, t);
        }
    }

    private static void Report(string kind, string message)
    {
        Debug.Log($"[NioCarUnity] {kind}: {message}");
        try
        {
            using (var unityPlayer = new AndroidJavaClass("com.unity3d.player.UnityPlayer"))
            using (var activity = unityPlayer.GetStatic<AndroidJavaObject>("currentActivity"))
            using (var bridge = new AndroidJavaClass("com.shuto.happyvalley.niopowerswapassist.core.unity.UnityBridge"))
            {
                bridge.CallStatic("onUnityMessage", kind, message);
            }
        }
        catch (Exception)
        {
            // Editor/standalone: Android bridge is absent.
        }
    }
}
