package com.shuto.happyvalley.niopowerswapassist

import com.shuto.happyvalley.niopowerswapassist.core.domain.VehicleControlAction
import com.shuto.happyvalley.niopowerswapassist.core.network.BackendApiClient
import com.shuto.happyvalley.niopowerswapassist.core.network.BackendApiException
import com.shuto.happyvalley.niopowerswapassist.core.network.PlanRouteInput
import com.shuto.happyvalley.niopowerswapassist.core.network.SendRouteInput
import com.shuto.happyvalley.niopowerswapassist.core.network.SendRoutePoiInput
import com.shuto.happyvalley.niopowerswapassist.core.security.BackendConfig
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class WriteGuardAndApiClientTest {
    private lateinit var server: MockWebServer
    private lateinit var config: BackendConfig
    private lateinit var client: BackendApiClient

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        config = BackendConfig(
            baseUrl = server.url("/").toString().trimEnd('/'),
            apiKey = "a".repeat(36),
            controlKey = "b".repeat(36)
        )
        client = BackendApiClient(configProvider = { config })
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun widgetInfo404OnOnvoReturnsNullSilently() = runTest {
        server.enqueue(MockResponse().setResponseCode(404).setBody("""{"error":"not_found"}"""))
        val res = client.getWidgetInfoOrNull()
        assertNull(res)
    }

    @Test
    fun actionSendsExactHeadersAndMirrorConfirmationRules() = runTest {
        server.enqueue(
            MockResponse().setResponseCode(200)
                .setBody("""{"action":"guard-on","status":"ok","verified":true,"mirrors":"expanded"}""")
        )
        val inputWithMirror = VehicleControlAction.buildActionInput(
            action = VehicleControlAction.GUARD_ON,
            expandMirrors = true
        )
        val outcome = client.executeVehicleAction(inputWithMirror)
        assertTrue(outcome.verified)

        val recorded = server.takeRequest()
        assertEquals("/api/v1/vehicle/action", recorded.path)
        assertEquals("Bearer ${"a".repeat(36)}", recorded.getHeader("Authorization"))
        assertEquals("b".repeat(36), recorded.getHeader("X-Vehicle-Control-Key"))
        val body = recorded.body.readUtf8()
        assertTrue(body.contains("ENABLE GUARD MODE"))
        assertTrue(body.contains("EXPAND MIRRORS"))

        val inputWithoutMirror = VehicleControlAction.buildActionInput(
            action = VehicleControlAction.GUARD_ON,
            expandMirrors = false
        )
        assertNull(inputWithoutMirror.mirrorConfirmation)
        assertNull(inputWithoutMirror.expandMirrors)

        server.enqueue(
            MockResponse().setResponseCode(200)
                .setBody("""{"action":"guard-on","status":"ok","verified":true}""")
        )
        client.executeVehicleAction(inputWithoutMirror)
        val recordedNoMirror = server.takeRequest().body.readUtf8()
        assertTrue(recordedNoMirror.contains("ENABLE GUARD MODE"))
        assertFalse(recordedNoMirror.contains("mirror_confirmation"))
        assertFalse(recordedNoMirror.contains("EXPAND MIRRORS"))
    }

    @Test(expected = IllegalArgumentException::class)
    fun acTemperatureOutOfRangeIsRejected() {
        VehicleControlAction.buildActionInput(
            action = VehicleControlAction.AC_ON,
            acTemperatureCelsius = 32.0
        )
    }

    @Test
    fun swapOrderUsesCreateSwapOrderConfirmationAndRejectsMissingControlKey() = runTest {
        server.enqueue(
            MockResponse().setResponseCode(200)
                .setBody("""{"order_id":"ord_123","station_id":"st_9","requested_battery_cap_level":2,"latitude":31.2,"longitude":121.4}""")
        )
        val outcome = client.createSwapOrder("st_9")
        assertEquals("ord_123", outcome.orderId)
        val recorded = server.takeRequest()
        assertTrue(recorded.body.readUtf8().contains("CREATE SWAP ORDER"))

        config = config.copy(controlKey = "")
        var thrown: BackendApiException? = null
        try {
            client.createSwapOrder("st_9")
        } catch (e: BackendApiException) {
            thrown = e
        }
        assertEquals("control_key_missing", thrown?.errorCode)
        assertFalse(server.requestCount > 1)
    }

    @Test
    fun acActionSerializesTemperatureAndRecirculation() = runTest {
        server.enqueue(
            MockResponse().setResponseCode(200)
                .setBody("""{"action":"ac-on","status":"verified","verified":true}""")
        )
        val acInput = VehicleControlAction.buildActionInput(
            action = VehicleControlAction.AC_ON,
            acTemperatureCelsius = 22.5,
            acRecirculation = 1
        )
        val out = client.executeVehicleAction(acInput)
        assertEquals("ac-on", out.action)
        val sent = server.takeRequest().body.readUtf8()
        assertTrue(sent.contains("START AC"))
        assertTrue(sent.contains("22.5"))
        assertTrue(sent.contains("\"recirculation\":1"))
    }

    @Test
    fun routePlanSendAndConfirmPopupFlow() = runTest {
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"plans":[{"route_id":"rt_1","tag_desc":"推荐","drive_distance_desc":"18km","poi_list":[{"name":"陆家嘴","latitude":31.23,"longitude":121.5,"station_type":"dest"}]}]}"""
            )
        )
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"status":"needs_confirm","result_code":"popup","confirmation_token":"tok_abc","popup_message":{"content":"覆盖车机当前导航？","left_btn_text":"取消","left_btn_action":0,"right_btn_text":"覆盖发送","right_btn_action":1}}"""
            )
        )
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"status":"sent","result_code":"success","toast_msg":"已发送到车机"}"""
            )
        )

        val dest = SendRoutePoiInput(name = "陆家嘴", latitude = 31.23, longitude = 121.5, stationType = "dest")
        val planOut = client.planRoute(PlanRouteInput(poiList = listOf(dest), includeChargeStops = true))
        assertEquals(1, planOut.plans.size)

        val sendOut = client.sendRouteToVehicle(
            SendRouteInput(poiList = planOut.plans.first().poiList, routeId = "rt_1", includeChargeStops = true)
        )
        assertEquals("tok_abc", sendOut.confirmationToken)
        assertEquals(1, sendOut.popupMessage?.rightBtnAction)

        val confirmOut = client.confirmSendRoute("tok_abc", 1)
        assertEquals("已发送到车机", confirmOut.toastMsg)
        val req3 = server.takeRequest() // plan
        server.takeRequest() // send
        val confirmReq = server.takeRequest()
        assertEquals("/api/v1/vehicle/route/plan", req3.path)
        assertEquals("/api/v1/vehicle/route/send/confirm", confirmReq.path)
        assertTrue(confirmReq.body.readUtf8().contains("tok_abc"))
    }
}
