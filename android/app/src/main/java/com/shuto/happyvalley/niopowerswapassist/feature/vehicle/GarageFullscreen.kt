package com.shuto.happyvalley.niopowerswapassist.feature.vehicle

import com.shuto.happyvalley.niopowerswapassist.core.designsystem.InAppToastHost
import android.app.Activity
import android.content.ContentValues
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.graphics.Rect
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.view.PixelCopy
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.shuto.happyvalley.niopowerswapassist.MainActivity
import com.shuto.happyvalley.niopowerswapassist.core.domain.VehicleDashboardUi
import com.shuto.happyvalley.niopowerswapassist.core.network.NioDirectConfiguratorClient
import com.shuto.happyvalley.niopowerswapassist.core.network.VehicleOptionCatalog
import com.shuto.happyvalley.niopowerswapassist.core.security.NioDirectConfig
import com.shuto.happyvalley.niopowerswapassist.core.unity.UnityBridge
import com.shuto.happyvalley.niopowerswapassist.core.unity.UnityVehicleParts
import com.shuto.happyvalley.niopowerswapassist.core.unity.UnityCardView
import com.shuto.happyvalley.niopowerswapassist.core.unity.UnityPlayerHolder
import java.io.File
import java.util.Calendar
import kotlinx.coroutines.delay
import org.json.JSONArray
import org.json.JSONObject

private val GarageBg = Color(0xFF070B10)
private val GaragePanel = Color(0xEB101721)
private val GarageText = Color(0xFFEDF4FB)
private val GarageMuted = Color(0xFF8E9EAE)
private val GarageAccent = Color(0xFF67D6FF)

private data class GarageOption(val featureCode: String, val optionCode: String, val label: String)
private data class ColorChoice(val code: String, val label: String, val swatch: Color)
private data class CameraChoice(val code: String, val label: String)

private val garageColors = listOf(
    ColorChoice("7", "云白", Color(0xFFE8E8E5)),
    ColorChoice("9", "星灰", Color(0xFF7B8389)),
    ColorChoice("6", "深空黑", Color(0xFF1C2228)),
    ColorChoice("598", "同温层蓝", Color(0xFF466A8B)),
    ColorChoice("1617", "远空紫", Color(0xFF765A9D)),
    ColorChoice("725", "镜空粉", Color(0xFFC995A1)),
    ColorChoice("961", "月辉银", Color(0xFF9199A0)),
    ColorChoice("724", "云初黄", Color(0xFFD9C27D)),
)

private val exteriorCameras = listOf(
    CameraChoice("main", "主视角"),
    CameraChoice("default", "默认"),
    CameraChoice("unlock", "解锁"),
    CameraChoice("window", "车窗"),
    CameraChoice("trunk", "尾门"),
    CameraChoice("air_condition", "空调"),
    CameraChoice("find_car", "寻车"),
    CameraChoice("bonnet", "前备箱"),
    CameraChoice("ventilate", "通风"),
    CameraChoice("passive", "被动"),
)

private val interiorPositions = listOf(
    "front_center" to "前排中",
    "back_center" to "后排中",
    "front_left" to "驾驶位",
    "front_right" to "副驾驶位",
    "back_left" to "后排左",
    "back_right" to "后排右",
)

private val sideLampModes = listOf(
    0 to "关闭",
    1 to "白色",
    2 to "蓝色",
    3 to "白色呼吸",
    4 to "蓝色呼吸",
)

@Composable
fun GarageFullscreen(
    dash: VehicleDashboardUi?,
    config: NioDirectConfig?,
    onSaveCustom: (String, Boolean) -> Unit,
    onClose: () -> Unit,
) {
    val context = LocalContext.current
    val activity = context.findActivity()
    val actualOptions = remember(config?.carOptionsJson) { parseGarageOptions(config?.carOptionsJson) }
    val effectiveOptions = remember(
        config?.carOptionsJson,
        config?.garageCustomOptionsJson,
        config?.garageCustomLocked
    ) {
        if (config?.garageCustomLocked == true) {
            parseGarageOptions(config.garageCustomOptionsJson).ifEmpty { actualOptions }
        } else actualOptions
    }
    val initialSelected = remember(
        config?.carOptionsJson,
        config?.garageCustomOptionsJson,
        config?.garageCustomLocked
    ) {
        effectiveOptions.associate { it.featureCode to it.optionCode }
    }
    var selected by remember(
        config?.carOptionsJson,
        config?.garageCustomOptionsJson,
        config?.garageCustomLocked
    ) { mutableStateOf(initialSelected) }
    var locked by remember { mutableStateOf(config?.garageCustomLocked == true) }
    var activeRail by remember { mutableStateOf("exterior") }
    var customTarget by remember { mutableStateOf<String?>(null) }
    var showPaintPicker by remember { mutableStateOf(false) }
    var customCode by remember { mutableStateOf("") }
    var lightSource by remember { mutableStateOf("day") }
    var envScene by remember { mutableStateOf(actualScene(dash)) }
    var motionDriving by remember { mutableStateOf(dash?.isDriving == true) }
    var weather by remember { mutableStateOf("clear") }
    var cameraView by remember { mutableStateOf("main") }
    var interiorPosition by remember { mutableStateOf<String?>(null) }
    var photoMode by remember { mutableStateOf(false) }
    var capturing by remember { mutableStateOf(false) }

    var partsState by remember { mutableStateOf(UnityVehicleParts.editorInitialParts(dash)) }
    var catalog by remember { mutableStateOf<VehicleOptionCatalog?>(null) }

    LaunchedEffect(config?.modelType, config?.modelSeries) {
        val current = config ?: return@LaunchedEffect
        catalog = runCatching { NioDirectConfiguratorClient().fetch(current) }.getOrNull()
    }

    val selectedModel = selected["F00001"] ?: config?.modelSeries.orEmpty()
    val selectedColor = selected["F00002"].orEmpty()
    val selectedWheel = selected["F00003"].orEmpty()
    val materialChoices = catalog?.byFeature?.get("F00024").orEmpty()

    val modelChoices = catalog?.byFeature?.get("F00001")?.map { it.code to it.name }.orEmpty().ifEmpty {
        effectiveOptions.filter { it.featureCode == "F00001" }
            .map { it.optionCode to it.label.ifBlank { it.optionCode } }
            .ifEmpty { listOf(selectedModel to selectedModel.ifBlank { "ET5T" }) }
    }
    val wheelChoices = catalog?.byFeature?.get("F00003")?.map { it.code to it.name }.orEmpty().ifEmpty {
        effectiveOptions.filter { it.featureCode == "F00003" }
            .map { it.optionCode to it.label.ifBlank { it.optionCode } }
            .ifEmpty { listOf(selectedWheel to selectedWheel.ifBlank { "20″ 花竞" }) }
    }
    val colorChoices = catalog?.byFeature?.get("F00002")?.map { option ->
        val swatch = garageColors.firstOrNull { it.code == option.code }?.swatch ?: Color(0xFF8A99A8)
        ColorChoice(option.code, option.name, swatch)
    }.orEmpty().ifEmpty { garageColors }
    val featureCodes = (actualOptions.map { it.featureCode } + effectiveOptions.map { it.featureCode } +
        catalog?.byFeature?.keys.orEmpty()).distinct()
        .filter { it !in setOf("F00001", "F00002", "F00003") }

    fun labelFor(feature: String, code: String): String =
        (actualOptions + effectiveOptions).firstOrNull { it.featureCode == feature && it.optionCode == code }?.label
            ?: code

    fun currentParts(): Map<String, Int> = partsState

    fun buildOptionsJson(): String {
        val result = JSONArray()
        selected.forEach { (feature, code) ->
            if (feature.isNotBlank() && code.isNotBlank()) {
                result.put(JSONObject().put("type", feature).put("code", code).put("desc", labelFor(feature, code)))
            }
        }
        return result.toString()
    }

    fun previewConfig(): NioDirectConfig? {
        val current = config ?: return null
        return current.copy(
            carOptionsJson = buildOptionsJson(),
            modelSeries = selectedModel.ifBlank { current.modelSeries },
            garageCustomLocked = false,
            garageCustomOptionsJson = "",
        )
    }

    fun applyVehicleConfig() {
        val updated = previewConfig() ?: return
        UnityBridge.sendGarageVehicle(context, updated, currentParts(), cameraView)
    }

    fun applyLightSource(source: String) {
        lightSource = source
        val calendar = Calendar.getInstance()
        calendar.set(Calendar.HOUR_OF_DAY, when (source) {
            "sunset" -> 18
            "night" -> 23
            else -> 12
        })
        calendar.set(Calendar.MINUTE, 0)
        calendar.set(Calendar.SECOND, 0)
        val timestamp = calendar.timeInMillis / 1000L
        val start = timestamp - (timestamp % 86_400L)
        val times = longArrayOf(start + 6 * 3_600L, start + 18 * 3_600L, timestamp)
        UnityBridge.sendUpdateTime(context, times[0], times[1], times[2])
        previewConfig()?.let { UnityBridge.sendGarageVehicle(context, it, currentParts(), cameraView, times) }
    }

    fun applyScene(name: String) {
        when (name) {
            "normal" -> UnityBridge.sendBackNormalScene(context)
            "charging" -> UnityBridge.sendChargingScene(context)
            else -> UnityBridge.sendSpecialScene(context, name)
        }
    }

    fun applyWeather(name: String) {
        weather = name
        UnityBridge.sendUpdateEnvironment(
            context,
            rainy = if (name == "rain") 1 else 0,
            cloudy = if (name == "cloudy") 1 else 0,
            yin = if (name == "overcast") 1 else 0,
        )
    }

    fun sendPartsNow(newParts: Map<String, Int>) {
        partsState = newParts
        UnityBridge.sendParts(context, newParts, force = true, cameraView = cameraView)
    }

    fun togglePart(key: String) {
        val old = partsState[key] ?: 0
        sendPartsNow(partsState + (key to if (old == 0) 1 else 0))
    }

    fun isWindowOpen(key: String): Boolean = (partsState[key] ?: 0) in 2..100

    fun toggleWindow(key: String) {
        sendPartsNow(partsState + (key to if (isWindowOpen(key)) 0 else 100))
    }

    fun selectCamera(view: String) {
        if (interiorPosition != null) {
            UnityBridge.sendExitInterior(context)
            interiorPosition = null
        }
        cameraView = view
        UnityBridge.sendCameraView(context, partsState, view)
    }

    fun enterInterior(position: String) {
        // The downloaded official mainscene only contains Controller.App.MainApp.
        // Interior commands 2017/2021 require Configurator.App, whose script is
        // not present in this resource bundle. Do not send invalid messages.
        com.shuto.happyvalley.niopowerswapassist.core.designsystem.InAppToast.show("当前官方车模资源包未包含车内场景")
    }

    fun exitInterior() {
        if (interiorPosition != null) UnityBridge.sendExitInterior(context)
        interiorPosition = null
        cameraView = "main"
        UnityBridge.sendCameraView(context, partsState, "main")
    }

    fun saveAndLock() {
        val json = buildOptionsJson()
        onSaveCustom(json, true)
        locked = true
        val current = config ?: return
        val saved = current.copy(
            garageCustomOptionsJson = json,
            garageCustomLocked = true,
            modelSeries = selectedModel.ifBlank { current.modelSeries },
        )
        UnityBridge.sendGarageVehicle(context, saved, currentParts(), cameraView)
    }

    fun resetActual() {
        onSaveCustom("", false)
        locked = false
        selected = actualOptions.associate { it.featureCode to it.optionCode }
        partsState = UnityVehicleParts.editorInitialParts(dash)
        lightSource = "day"
        envScene = actualScene(dash)
        motionDriving = dash?.isDriving == true
        weather = "clear"
        cameraView = "main"
        interiorPosition = null
        val current = config ?: return
        val actual = current.copy(garageCustomLocked = false, garageCustomOptionsJson = "")
        UnityBridge.sendGarageVehicle(context, actual, partsState, "main")
        val sceneNow = actualScene(dash)
        if (dash?.isDriving == true && sceneNow == "normal") applyScene("driving") else applyScene(sceneNow)
    }

    DisposableEffect(Unit) {
        activity?.setGarageMode(true)
        onDispose { activity?.setGarageMode(false) }
    }

    LaunchedEffect(Unit) {
        // The official Unity player resets the Activity to its portrait
        // orientation on resume. Keep the garage landscape while it is open.
        while (true) {
            activity?.let {
                if (it.requestedOrientation != android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE) {
                    it.requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
                }
            }
            delay(350L)
        }
    }

    BackHandler {
        if (photoMode) photoMode = false else onClose()
    }

    LaunchedEffect(capturing) {
        if (capturing) {
            delay(140L)
            activity?.let { capturePhoto(it) { message ->
                com.shuto.happyvalley.niopowerswapassist.core.designsystem.InAppToast.show(message)
                capturing = false
            } } ?: run { capturing = false }
        }
    }

    Box(Modifier.fillMaxSize().background(GarageBg)) {
        InAppToastHost(modifier = Modifier.matchParentSize().zIndex(100f))
        AndroidView(
            factory = { ctx -> UnityCardView(ctx) },
            modifier = Modifier.fillMaxSize()
        )

        if (!capturing) {
            Row(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .fillMaxWidth()
                    .padding(horizontal = 22.dp, vertical = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(42.dp)
                        .clip(CircleShape)
                        .background(Color(0xB80A1118))
                        .clickable { if (photoMode) photoMode = false else onClose() },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Outlined.ArrowBack, contentDescription = "返回", tint = Color(0xFFD7F3FF))
                }
                Text("NIO GARAGE", color = GarageText, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
                Text("3D STUDIO", color = GarageMuted, fontSize = 10.sp, letterSpacing = 2.sp)
                if (locked) {
                    Text("已保存自定义", color = Color(0xFFFFC66D), fontSize = 9.sp, letterSpacing = 0.4.sp)
                }
                Spacer(Modifier.weight(1f))
                if (photoMode) {
                    Text("PHOTO MODE", color = GarageAccent, fontSize = 11.sp, letterSpacing = 2.sp)
                    GaragePill("退出拍照", active = true) { photoMode = false }
                } else {
                    dash?.modelType?.let { Text(it, color = GarageMuted, fontSize = 11.sp) }
                    GaragePill("拍照模式") { photoMode = true }
                }
            }

            if (!photoMode) {
                Column(
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .padding(start = 8.dp, top = 64.dp, bottom = 8.dp)
                        .fillMaxHeight(),
                    verticalArrangement = Arrangement.Top,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    GarageRail("外观", activeRail == "exterior") { activeRail = "exterior" }
                    GarageRail("选装", activeRail == "options") { activeRail = "options" }
                    GarageRail("部件", activeRail == "parts") { activeRail = "parts" }
                    GarageRail("灯光", activeRail == "light") { activeRail = "light" }
                    GarageRail("环境", activeRail == "environment") { activeRail = "environment" }
                    GarageRail("视角", activeRail == "views") { activeRail = "views" }
                    GarageRail("运动", activeRail == "motion") { activeRail = "motion" }
                }

                Column(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(top = 64.dp, end = 22.dp, bottom = 8.dp)
                        .width(342.dp)
                        .fillMaxHeight(0.82f)
                        .clip(RoundedCornerShape(22.dp))
                        .background(GaragePanel)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 18.dp, vertical = 18.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text("车辆编辑", color = GarageText, fontSize = 21.sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.weight(1f))
                        Text(if (locked) "已保存自定义" else "实时配置", color = if (locked) Color(0xFFFFC66D) else GarageAccent, fontSize = 9.sp, letterSpacing = 0.4.sp)
                    }

                    if (activeRail == "exterior") {
                        GarageSection("年款 / 版本", "MODEL YEAR") {
                            GarageChips(modelChoices, selectedModel) {
                                selected = selected + ("F00001" to it)
                                applyVehicleConfig()
                            }
                        }
                        GarageSection("车身颜色", "PAINT") {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                colorChoices.forEach { color ->
                                    Box(
                                        modifier = Modifier
                                            .size(30.dp)
                                            .clip(CircleShape)
                                            .background(color.swatch)
                                            .clickable {
                                                selected = selected + ("F00002" to color.code)
                                                applyVehicleConfig()
                                            }
                                            .then(if (selectedColor == color.code) Modifier.background(Color.White, CircleShape) else Modifier)
                                    ) {
                                        if (selectedColor == color.code) {
                                            Box(Modifier.align(Alignment.Center).size(10.dp).clip(CircleShape).background(Color(0xFF071018)))
                                        }
                                    }
                                }
                            }
                            Text(colorChoices.firstOrNull { it.code == selectedColor }?.label ?: "自定义颜色", color = GarageMuted, fontSize = 10.sp)
                            Spacer(Modifier.height(4.dp))
                            Text("颜色与材质选择器", color = GarageAccent, fontSize = 10.sp, modifier = Modifier.clickable { showPaintPicker = true })
                        }
                        if (materialChoices.isNotEmpty()) {
                            GarageSection("内饰材质", "MATERIAL") {
                                GarageChips(materialChoices.map { it.code to it.name }, selected["F00024"].orEmpty()) {
                                    selected = selected + ("F00024" to it)
                                    applyVehicleConfig()
                                }
                            }
                        }
                        GarageSection("轮毂", "WHEEL") {
                            GarageChips(wheelChoices, selectedWheel) {
                                selected = selected + ("F00003" to it)
                                applyVehicleConfig()
                            }
                        }
                    }

                    if (activeRail == "options") {
                        GarageSection("全部官方选装", "ALL OPTIONS") {
                            Text("选项实时读取自官方配置目录；点击选择，保存后整体锁定。", color = GarageMuted, fontSize = 9.sp)
                            featureCodes.forEach { feature ->
                                val code = selected[feature].orEmpty()
                                val options = catalog?.byFeature?.get(feature).orEmpty()
                                if (options.isNotEmpty()) {
                                    Text(feature + "  " + labelFor(feature, code), color = Color(0xFF8FA4B6), fontSize = 9.sp)
                                    options.chunked(3).forEach { chunk ->
                                        GarageChips(chunk.map { it.code to it.name }, code) {
                                            selected = selected + (feature to it)
                                            applyVehicleConfig()
                                        }
                                    }
                                } else {
                                    GarageOptionRow(
                                        feature = feature,
                                        title = labelFor(feature, code),
                                        code = code,
                                        onClick = {}
                                    )
                                }
                            }
                        }
                    }

                    if (activeRail == "parts") {
                        GarageSection("车门", "DOORS") {
                            GarageToggle("左前门", "FRONT LEFT", partsState["door_front_left"] == 1) { togglePart("door_front_left") }
                            GarageToggle("右前门", "FRONT RIGHT", partsState["door_front_right"] == 1) { togglePart("door_front_right") }
                            GarageToggle("左后门", "REAR LEFT", partsState["door_rear_left"] == 1) { togglePart("door_rear_left") }
                            GarageToggle("右后门", "REAR RIGHT", partsState["door_rear_right"] == 1) { togglePart("door_rear_right") }
                        }
                        GarageSection("车窗", "WINDOWS") {
                            GarageToggle("左前窗", "FRONT LEFT", isWindowOpen("window_front_left")) { toggleWindow("window_front_left") }
                            GarageToggle("右前窗", "FRONT RIGHT", isWindowOpen("window_front_right")) { toggleWindow("window_front_right") }
                            GarageToggle("左后窗", "REAR LEFT", isWindowOpen("window_rear_left")) { toggleWindow("window_rear_left") }
                            GarageToggle("右后窗", "REAR RIGHT", isWindowOpen("window_rear_right")) { toggleWindow("window_rear_right") }
                            GarageToggle("天窗", "SUNROOF", isWindowOpen("window_top")) { toggleWindow("window_top") }
                        }
                        GarageSection("开闭件", "OPEN") {
                            GarageToggle("尾门", "TAILGATE", partsState["trunk"] == 1) { togglePart("trunk") }
                            GarageToggle("前备箱", "FRUNK", partsState["bonnet"] == 1) { togglePart("bonnet") }
                            GarageToggle("后视镜折叠", "MIRROR", partsState["rear_view"] == 0) { togglePart("rear_view") }
                            GarageToggle("电动拖钩", "HOOK", partsState["hook"] == 1) { togglePart("hook") }
                        }
                        GarageSection("车门锁", "LOCK") {
                            GarageToggle("左前锁", "LOCK FRONT LEFT", partsState["door_lock_front_left"] == 0) { togglePart("door_lock_front_left") }
                            GarageToggle("右前锁", "LOCK FRONT RIGHT", partsState["door_lock_front_right"] == 0) { togglePart("door_lock_front_right") }
                            GarageToggle("左后锁", "LOCK REAR LEFT", partsState["door_lock_rear_left"] == 0) { togglePart("door_lock_rear_left") }
                            GarageToggle("右后锁", "LOCK REAR RIGHT", partsState["door_lock_rear_right"] == 0) { togglePart("door_lock_rear_right") }
                            GarageToggle("空调", "AIR CONDITION", partsState["air_condition"] == 1) { togglePart("air_condition") }
                        }
                    }

                    if (activeRail == "light") {
                        GarageSection("官方支持的车灯", "LIGHTS") {
                            Text("前日行灯与寻车灯读取车辆实时状态；后尾灯、侧灯可在编辑模式手动控制。", color = GarageMuted, fontSize = 9.sp)
                            GarageToggle("前日行灯", "FRONT DRL", partsState["light_double_dash"] == 1) { togglePart("light_double_dash") }
                            GarageToggle("后尾灯", "TAIL LAMP", partsState["light_tail_lamp"] == 1) { togglePart("light_tail_lamp") }
                            GarageToggle("寻车灯", "FIND CAR", partsState["find_car"] == 1) { togglePart("find_car") }
                        }
                        GarageSection("侧灯模式", "SIDE LAMP") {
                            sideLampModes.chunked(3).forEach { chunk ->
                                GarageChips(
                                    chunk.map { it.first.toString() to it.second },
                                    (partsState["light_side_lamp"] ?: 0).toString()
                                ) {
                                    sendPartsNow(partsState + ("light_side_lamp" to it.toInt()))
                                }
                            }
                            Text("白色 / 蓝色 / 呼吸模式由官方 SideLampType 控制。", color = GarageMuted, fontSize = 9.sp)
                        }
                    }

                    if (activeRail == "environment") {
                        GarageSection("环境场景", "SCENE") {
                            Text("天空与光照自动跟随官方时间；下方可切换环境场景。", color = GarageMuted, fontSize = 9.sp)
                            GarageChips(
                                listOf("normal" to "展厅", "charging" to "充电", "swaping" to "换电", "repairing" to "维修"),
                                if (!motionDriving) envScene else null
                            ) {
                                envScene = it
                                motionDriving = false
                                applyScene(it)
                            }
                        }
                    }

                    if (activeRail == "views") {
                        GarageSection("车外视角", "EXTERIOR") {
                            Text("选择车辆展示角度。", color = GarageMuted, fontSize = 9.sp)
                            exteriorCameras.chunked(3).forEach { chunk ->
                                GarageChips(chunk.map { it.code to it.label }, if (interiorPosition == null) cameraView else null) { selectCamera(it) }
                            }
                        }
                    }

                    if (activeRail == "motion") {
                        GarageSection("车辆运动状态", "MOTION") {
                            GarageChips(
                                listOf("normal" to "静止", "driving" to "行驶"),
                                if (motionDriving) "driving" else "normal"
                            ) {
                                if (it == "driving") {
                                    motionDriving = true
                                    envScene = "normal"
                                    applyScene("driving")
                                } else {
                                    motionDriving = false
                                    applyScene(envScene)
                                }
                            }
                        }
                        GarageSection("当前状态", "STATE") {
                            Text(
                                "车型 ${selectedModel.ifBlank { "-" }} · 颜色 ${selectedColor.ifBlank { "-" }} · 轮毂 ${selectedWheel.ifBlank { "-" }}",
                                color = GarageMuted, fontSize = 10.sp
                            )
                            Text(
                                "场景 ${if (motionDriving) "driving" else envScene} · 侧灯 ${partsState["light_side_lamp"] ?: 0}",
                                color = GarageMuted, fontSize = 10.sp
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .padding(horizontal = 26.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text("NIO 3D 车模", color = GarageMuted, fontSize = 9.sp, letterSpacing = 0.4.sp)
                    Spacer(Modifier.weight(1f))
                    GaragePill("重置实车") { resetActual() }
                    GaragePill(if (locked) "重新保存" else "保存并锁定", active = true) { saveAndLock() }
                }
            } else {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 30.dp)
                        .size(68.dp)
                        .clip(CircleShape)
                        .background(Color(0x55FFFFFF))
                        .clickable { capturing = true },
                    contentAlignment = Alignment.Center
                ) {
                    Box(Modifier.size(46.dp).clip(CircleShape).background(Color.White))
                }
            }
        }
    }

    if (showPaintPicker) {
        AlertDialog(
            onDismissRequest = { showPaintPicker = false },
            containerColor = Color(0xFF101721),
            title = { Text("颜色与材质", color = GarageText, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("官方车漆", color = GarageMuted, fontSize = 10.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        colorChoices.forEach { color ->
                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(CircleShape)
                                    .background(color.swatch)
                                    .then(if (selectedColor == color.code) Modifier.background(Color.White, CircleShape) else Modifier)
                                    .clickable {
                                        selected = selected + ("F00002" to color.code)
                                        applyVehicleConfig()
                                    }
                            )
                        }
                    }
                    if (materialChoices.isNotEmpty()) {
                        Text("内饰材质", color = GarageMuted, fontSize = 10.sp)
                        GarageChips(materialChoices.map { it.code to it.name }, selected["F00024"].orEmpty()) {
                            selected = selected + ("F00024" to it)
                            applyVehicleConfig()
                        }
                    }
                    Text("官方目录提供全部 8 种车漆与当前年款可选材质。", color = GarageMuted, fontSize = 9.sp)
                }
            },
            confirmButton = { TextButton(onClick = { showPaintPicker = false }) { Text("完成", color = GarageAccent) } }
        )
    }

    if (customTarget != null) {
        val feature = customTarget.orEmpty()
        val title = when (feature) {
            "F00001" -> "自定义车型代码"
            "F00002" -> "自定义颜色代码"
            "F00003" -> "自定义轮毂代码"
            else -> "自定义选装代码 $feature"
        }
        AlertDialog(
            onDismissRequest = { customTarget = null },
            title = { Text(title) },
            text = {
                OutlinedTextField(
                    value = customCode,
                    onValueChange = { customCode = it },
                    label = { Text("官方 option code") },
                    singleLine = true
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val code = customCode.trim()
                    if (feature.isNotBlank() && code.isNotBlank()) {
                        selected = selected + (feature to code)
                    }
                    customTarget = null
                    applyVehicleConfig()
                }) { Text("应用") }
            },
            dismissButton = {
                TextButton(onClick = { customTarget = null }) { Text("取消") }
            }
        )
    }
}

@Composable
private fun GarageSection(title: String, subtitle: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, color = Color(0xFFB8C7D5), fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.width(8.dp))
            Text(subtitle, color = Color(0xFF607587), fontSize = 9.sp, letterSpacing = 1.2.sp)
        }
        content()
    }
}

@Composable
private fun GarageRail(label: String, active: Boolean, onClick: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(0.dp)) {
        Box(
            modifier = Modifier
                .size(24.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(if (active) Color(0x2467D6FF) else Color(0x260A1118))
                .clickable(onClick = onClick),
            contentAlignment = Alignment.Center
        ) {
            Text(label.take(1), color = if (active) GarageAccent else GarageMuted, fontSize = 10.sp, fontWeight = FontWeight.Bold)
        }
        Text(label, color = if (active) GarageAccent else GarageMuted, fontSize = 7.sp, lineHeight = 8.sp)
    }
}

@Composable
private fun GarageChips(
    choices: List<Pair<String, String>>,
    selected: String?,
    onClick: (String) -> Unit,
) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        choices.forEach { (code, label) ->
            val active = code == selected
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(11.dp))
                    .background(if (active) Color(0x2267D6FF) else Color(0x14FFFFFF))
                    .clickable { onClick(code) }
                    .padding(horizontal = 4.dp, vertical = 9.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    label,
                    color = if (active) Color(0xFFD7F3FF) else Color(0xFFB0C0CE),
                    fontSize = 10.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun GarageToggle(label: String, subtitle: String, checked: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(label, color = Color(0xFFC8D5E1), fontSize = 12.sp)
            Text(subtitle, color = GarageMuted, fontSize = 8.sp, letterSpacing = 1.sp)
        }
        Box(
            modifier = Modifier
                .width(36.dp)
                .height(20.dp)
                .clip(RoundedCornerShape(99.dp))
                .background(if (checked) Color(0x3867D6FF) else Color(0xFF1C2A35))
                .padding(3.dp)
        ) {
            Box(
                modifier = Modifier
                    .align(if (checked) Alignment.CenterEnd else Alignment.CenterStart)
                    .size(14.dp)
                    .clip(CircleShape)
                    .background(if (checked) GarageAccent else Color(0xFF7E93A4))
            )
        }
    }
}

@Composable
private fun GarageOptionRow(feature: String, title: String, code: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Color(0x14FFFFFF)).clickable(onClick = onClick).padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(feature, color = Color(0xFF7E9BAF), fontSize = 8.sp, letterSpacing = 1.sp)
            Text(title, color = Color(0xFFC8D5E1), fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Text(code, color = GarageAccent, fontSize = 9.sp)
    }
}

@Composable
private fun GaragePill(label: String, active: Boolean = false, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(99.dp))
            .background(if (active) GarageAccent else Color(0xB80A1118))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 9.dp)
    ) {
        Text(label, color = if (active) Color(0xFF061018) else Color(0xFFC3D1DF), fontSize = 11.sp, fontWeight = if (active) FontWeight.Bold else FontWeight.Normal)
    }
}

private fun actualScene(dash: VehicleDashboardUi?): String = when {
    dash?.isSwapping == true -> "swaping"
    dash?.isRepairing == true -> "repairing"
    dash?.isCharging == true -> "charging"
    else -> "normal"
}

private fun parseGarageOptions(json: String?): List<GarageOption> {
    if (json.isNullOrBlank()) return emptyList()
    return runCatching {
        val array = JSONArray(json)
        buildList {
            for (i in 0 until array.length()) {
                val item = array.optJSONObject(i) ?: continue
                val type = item.optString("type")
                val code = item.optString("code")
                if (type.isNotBlank() && code.isNotBlank()) {
                    add(GarageOption(type, code, item.optString("desc").ifBlank { code }))
                }
            }
        }
    }.getOrDefault(emptyList())
}

private fun capturePhoto(activity: Activity, onDone: (String) -> Unit) {
    val unity = UnityPlayerHolder.player
    if (unity == null) {
        onDone("拍照失败：3D 视图不可用")
        return
    }
    val location = IntArray(2)
    unity.getLocationInWindow(location)
    val width = unity.width.coerceAtLeast(1)
    val height = unity.height.coerceAtLeast(1)
    val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    val rect = Rect(location[0], location[1], location[0] + width, location[1] + height)
    PixelCopy.request(
        activity.window,
        rect,
        bitmap,
        { result ->
            if (result != PixelCopy.SUCCESS) {
                onDone("拍照失败：无法读取 3D 画面")
                return@request
            }
            onDone(savePhoto(activity, bitmap))
        },
        Handler(Looper.getMainLooper())
    )
}

private fun savePhoto(activity: Activity, bitmap: Bitmap): String {
    val name = "nio_garage_${System.currentTimeMillis()}.png"
    return runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, name)
                put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/NioAssist")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
            val uri: Uri = activity.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                ?: error("无法创建相册条目")
            activity.contentResolver.openOutputStream(uri)?.use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
                ?: error("无法写入相册")
            values.clear()
            values.put(MediaStore.Images.Media.IS_PENDING, 0)
            activity.contentResolver.update(uri, values, null, null)
            "照片已保存到相册 / Pictures/NioAssist"
        } else {
            val dir = File(activity.getExternalFilesDir(Environment.DIRECTORY_PICTURES), "NioAssist").apply { mkdirs() }
            val file = File(dir, name)
            file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            "照片已保存到 ${file.absolutePath}"
        }
    }.getOrElse { "拍照保存失败：${it.message ?: "未知错误"}" }
}

private fun Context.findActivity(): MainActivity? {
    var current: Context? = this
    while (current is ContextWrapper) {
        if (current is MainActivity) return current
        current = current.baseContext
    }
    return current as? MainActivity
}
