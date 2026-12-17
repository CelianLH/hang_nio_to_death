package com.shuto.happyvalley.niopowerswapassist.core.network

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull

@OptIn(ExperimentalSerializationApi::class)
val BackendJson: Json = Json {
    ignoreUnknownKeys = true
    isLenient = true
    coerceInputValues = true
    explicitNulls = false
    encodeDefaults = true
}

/** Accepts JSON numbers, booleans (`true`->1, `false`->0), or numeric strings cleanly. */
object FlexibleFlagIntSerializer : KSerializer<Int?> {
    override val descriptor: SerialDescriptor =
        PrimitiveSerialDescriptor("FlexibleFlagInt", PrimitiveKind.INT)

    override fun deserialize(decoder: Decoder): Int? {
        val jsonDecoder = decoder as? JsonDecoder ?: return runCatching { decoder.decodeInt() }.getOrNull()
        val element = jsonDecoder.decodeJsonElement() as? JsonPrimitive ?: return null
        element.intOrNull?.let { return it }
        element.booleanOrNull?.let { return if (it) 1 else 0 }
        val text = element.content.trim().lowercase()
        return when (text) {
            "true", "yes" -> 1
            "false", "no" -> 0
            else -> text.toIntOrNull() ?: text.toDoubleOrNull()?.toInt()
        }
    }

    override fun serialize(encoder: Encoder, value: Int?) {
        if (value == null) encoder.encodeNull() else encoder.encodeInt(value)
    }
}

@Serializable
data class ApiErrorResponse(
    val error: String = "",
    val message: String? = null,
    @SerialName("debug_msg") val debugMsg: String? = null
)

@Serializable
data class HealthResponse(
    val status: String = "ok"
)

@Serializable
data class PollRunSummary(
    @SerialName("started_at") val startedAt: String = "",
    @SerialName("finished_at") val finishedAt: String = "",
    val outcome: String = "",
    val message: String? = null,
    @SerialName("snapshot_id") val snapshotId: String? = null
)

@Serializable
data class ServiceStatus(
    @SerialName("vehicle_configured") val vehicleConfigured: Boolean = false,
    @SerialName("station_configured") val stationConfigured: Boolean = false,
    @SerialName("station_template_configured") val stationTemplateConfigured: Boolean = false,
    @SerialName("service_order_configured") val serviceOrderConfigured: Boolean = false,
    @SerialName("poll_interval_seconds") val pollIntervalSeconds: Int = 0,
    @SerialName("service_order_poll_interval_seconds") val serviceOrderPollIntervalSeconds: Int = 0,
    @SerialName("poll_in_progress") val pollInProgress: Boolean = false,
    @SerialName("snapshot_count") val snapshotCount: Int = 0,
    @SerialName("confirmed_count") val confirmedCount: Int = 0,
    @SerialName("candidate_count") val candidateCount: Int = 0,
    @SerialName("observed_service_order_count") val observedServiceOrderCount: Int = 0,
    @SerialName("last_poll") val lastPoll: PollRunSummary? = null
)

@Serializable
data class PollOutcome(
    val outcome: String = "",
    val message: String = "",
    @SerialName("snapshot_id") val snapshotId: String? = null,
    @SerialName("battery_count") val batteryCount: Int? = null,
    @SerialName("candidate_event_id") val candidateEventId: String? = null
)

// region Auth
@Serializable
data class NioSmsInput(val mobile: String)

@Serializable
data class NioSmsChallenge(
    @SerialName("challenge_id") val challengeId: String = "",
    @SerialName("expires_in_seconds") val expiresInSeconds: Int = 300
)

@Serializable
data class NioLoginInput(
    @SerialName("challenge_id") val challengeId: String,
    @SerialName("verification_code") val verificationCode: String
)

@Serializable
data class NioLoginResult(
    @SerialName("result_code") val resultCode: String = "",
    @SerialName("backend_config_saved") val backendConfigSaved: Boolean? = null,
    @SerialName("vehicle_client_reloaded") val vehicleClientReloaded: Boolean? = null,
    val data: JsonObject? = null
)
// endregion

// region Vehicle status & profile
@Serializable
data class VehicleProfile(
    @SerialName("vehicle_id") val vehicleId: String = "",
    @SerialName("display_name") val displayName: String? = null,
    @SerialName("model_type") val modelType: String? = null,
    val color: String? = null,
    @SerialName("image_available") val imageAvailable: Boolean = false,
    @SerialName("image_url") val imageUrl: String? = null,
    @SerialName("image_sha256") val imageSha256: String? = null,
    @SerialName("image_fetched_at") val imageFetchedAt: String? = null
)

@Serializable
data class UpstreamVehicleStatusResponse(
    @SerialName("result_code") val resultCode: String? = null,
    @SerialName("server_time") val serverTime: Long? = null,
    val data: VehicleStatusPayload? = null
)

@Serializable
data class UpstreamWidgetInfoResponse(
    @SerialName("result_code") val resultCode: String? = null,
    @SerialName("server_time") val serverTime: Long? = null,
    val data: WidgetDataPayload? = null
)

@Serializable
data class WidgetDataPayload(
    val status: VehicleStatusPayload? = null
)

@Serializable
data class VehicleStatusPayload(
    @SerialName("vehicle_id") val vehicleId: String = "",
    @SerialName("connection_status") val connectionStatus: ConnectionStatusDto? = null,
    @SerialName("exterior_status") val exteriorStatus: ExteriorStatusDto? = null,
    @SerialName("special_status") val specialStatus: SpecialStatusDto? = null,
    @SerialName("position_status") val positionStatus: PositionStatusDto? = null,
    @SerialName("soc_status") val socStatus: SocStatusDto? = null,
    @SerialName("hvac_status") val hvacStatus: HvacStatusDto? = null,
    @SerialName("door_status") val doorStatus: DoorStatusDto? = null,
    @SerialName("window_status") val windowStatus: WindowStatusDto? = null,
    @SerialName("tyre_status") val tyreStatus: TyreStatusDto? = null,
    @SerialName("light_status") val lightStatus: LightStatusDto? = null,
    @SerialName("ac_status") val acStatus: AcStatusDto? = null,
    @SerialName("parking_mode_status") val parkingModeStatus: ParkingModeStatusDto? = null,
    @SerialName("off_car_mode_status") val offCarModeStatus: OffCarModeStatusDto? = null,
    @SerialName("offcar_mode_status") val offCarModeStatusAlt: OffCarModeStatusDto? = null,
    @SerialName("find_me") val findMe: Int? = null,
    @SerialName("find_me_open") val findMeOpen: Boolean? = null,
)

@Serializable
data class ConnectionStatusDto(
    val connected: Boolean? = null
)

@Serializable
data class ExteriorStatusDto(
    val mileage: Double? = null,
    @SerialName("vehicle_state") val vehicleState: Int? = null,
    @SerialName("elec_tow_sts") val elecTowSts: Int? = null
)

@Serializable
data class TyreStatusDto(
    @SerialName("front_left_wheel_press_bar") val frontLeftPressBar: Float? = null,
    @SerialName("front_left_wheel_temp") val frontLeftTemp: Int? = null,
    @Serializable(with = FlexibleFlagIntSerializer::class) @SerialName("front_left_wheel_press_alarm") val frontLeftPressAlarm: Int? = null,
    @Serializable(with = FlexibleFlagIntSerializer::class) @SerialName("front_left_wheel_temp_alarm") val frontLeftTempAlarm: Int? = null,
    @SerialName("front_right_wheel_press_bar") val frontRightPressBar: Float? = null,
    @SerialName("front_right_wheel_temp") val frontRightTemp: Int? = null,
    @Serializable(with = FlexibleFlagIntSerializer::class) @SerialName("front_right_wheel_press_alarm") val frontRightPressAlarm: Int? = null,
    @Serializable(with = FlexibleFlagIntSerializer::class) @SerialName("front_right_wheel_temp_alarm") val frontRightTempAlarm: Int? = null,
    @SerialName("rear_left_wheel_press_bar") val rearLeftPressBar: Float? = null,
    @SerialName("rear_left_wheel_temp") val rearLeftTemp: Int? = null,
    @Serializable(with = FlexibleFlagIntSerializer::class) @SerialName("rear_left_wheel_press_alarm") val rearLeftPressAlarm: Int? = null,
    @Serializable(with = FlexibleFlagIntSerializer::class) @SerialName("rear_left_wheel_temp_alarm") val rearLeftTempAlarm: Int? = null,
    @SerialName("rear_right_wheel_press_bar") val rearRightPressBar: Float? = null,
    @SerialName("rear_right_wheel_temp") val rearRightTemp: Int? = null,
    @Serializable(with = FlexibleFlagIntSerializer::class) @SerialName("rear_right_wheel_press_alarm") val rearRightPressAlarm: Int? = null,
    @Serializable(with = FlexibleFlagIntSerializer::class) @SerialName("rear_right_wheel_temp_alarm") val rearRightTempAlarm: Int? = null,
)

@Serializable
data class LightStatusDto(
    @SerialName("day_ti_runng_li_sts") val dayTiRunLiOn: Int? = null,
    @SerialName("hazard_light_work_sts") val hazardLightWorkSts: Int? = null,
    @SerialName("parking_light_le_on") val parkingLightLeOn: Int? = null,
    @SerialName("parking_light_ri_on") val parkingLightRiOn: Int? = null,
)

@Serializable
data class SpecialStatusDto(
    @Serializable(with = FlexibleFlagIntSerializer::class) val swapping: Int? = null,
    @Serializable(with = FlexibleFlagIntSerializer::class) val repairing: Int? = null,
    @Serializable(with = FlexibleFlagIntSerializer::class) val repaired: Int? = null,
    @Serializable(with = FlexibleFlagIntSerializer::class) @SerialName("vehl_repaired") val vehlRepaired: Int? = null,
    @Serializable(with = FlexibleFlagIntSerializer::class) @SerialName("fota_status") val fotaStatus: Int? = null,
    @Serializable(with = FlexibleFlagIntSerializer::class) val fota: Int? = null,
    @Serializable(with = FlexibleFlagIntSerializer::class) val svt: Int? = null,
    @Serializable(with = FlexibleFlagIntSerializer::class) @SerialName("vehl_svt") val vehlSvt: Int? = null,
    @SerialName("repair_sample_time") val repairSampleTime: Long? = null,
    @SerialName("preparing_sample_time") val preparingSampleTime: Long? = null,
    @SerialName("preparing_countdown_seconds") val preparingCountdownSeconds: Long? = null,
    @SerialName("svt_sample_time") val svtSampleTime: Long? = null
)

@Serializable
data class PositionStatusDto(
    val latitude: Double? = null,
    val longitude: Double? = null,
    @SerialName("sample_time") val sampleTime: Long? = null
)

@Serializable
data class SocStatusDto(
    val soc: Double? = null,
    @SerialName("remaining_range") val remainingRange: Double? = null,
    @SerialName("remaining_actual_range") val remainingActualRange: Double? = null,
    @SerialName("charge_state") val chargeState: Int? = null,
    @SerialName("charging_current") val chargingCurrent: Double? = null,
    @SerialName("charging_power") val chargingPower: Double? = null,
    @SerialName("charging_voltage") val chargingVoltage: Double? = null,
    @SerialName("max_soc") val maxSoc: Double? = null,
    @SerialName("max_soc_enable_on_vehl") val maxSocEnabled: Boolean? = null,
    @SerialName("sample_time") val sampleTime: Long? = null
)

@Serializable
data class HvacStatusDto(
    val temperature: Double? = null,
    @SerialName("outside_temperature") val outsideTemperature: Double? = null,
    @SerialName("air_conditioner_on") val airConditionerOn: Boolean? = null,
    @SerialName("hvac_rec_sts") val hvacRecSts: Int? = null,
    @SerialName("ccu_acmax_lamp_req") val ccuAcMaxLampReq: Int? = null,
    @SerialName("ccu_heating_max_lamp_req") val ccuHeatingMaxLampReq: Int? = null,
    @SerialName("ccu_heatg_max_lamp_req") val ccuHeatgMaxLampReq: Int? = null,
    @SerialName("ccu_max_defrst_sts") val ccuMaxDefrstSts: Int? = null
)

@Serializable
data class DoorStatusDto(
    @SerialName("vehicle_lock_status") val vehicleLockStatus: Int? = null,
    @SerialName("door_ajar_front_left_status") val doorAjarFrontLeft: Int? = null,
    @SerialName("door_ajar_front_right_status") val doorAjarFrontRight: Int? = null,
    @SerialName("door_ajar_rear_left_status") val doorAjarRearLeft: Int? = null,
    @SerialName("door_ajar_rear_right_status") val doorAjarRearRight: Int? = null,
    @SerialName("tailgate_ajar_status") val tailgateAjar: Int? = null,
    @SerialName("engine_hood_ajar_status") val engineHoodAjar: Int? = null,
)

@Serializable
data class AcStatusDto(
    @SerialName("frnt_power_on") val frontPowerOn: Int? = null,
    @SerialName("frnt_auto_on") val frontAutoOn: Int? = null,
    @SerialName("frnt_le_temp") val frontLeftTemp: Double? = null,
    @SerialName("frnt_ri_temp") val frontRightTemp: Double? = null,
    @SerialName("max_ac_on") val maxAcOn: Int? = null,
    @SerialName("max_heating_on") val maxHeatingOn: Int? = null,
    @SerialName("hvac_mode") val hvacMode: Int? = null
)

@Serializable
data class ParkingModeStatusDto(
    @SerialName("defender_mode") val defenderMode: Int? = null,
)

@Serializable
data class OffCarModeStatusDto(
    @SerialName("defender_mode") val defenderMode: Int? = null,
)

@Serializable
data class WindowStatusDto(
    @SerialName("win_front_left_posn") val frontLeftPosition: Int? = null,
    @SerialName("win_front_right_posn") val frontRightPosition: Int? = null,
    @SerialName("win_rear_left_posn") val rearLeftPosition: Int? = null,
    @SerialName("win_rear_right_posn") val rearRightPosition: Int? = null,
    @SerialName("sun_roof_posn") val sunRoofPosition: Int? = null,
    @SerialName("mirr_frnt_le_sts") val mirrorFrontLeftStatus: Int? = null,
)

@Serializable
data class VehicleSnapshot(
    @SerialName("vehicle_id") val vehicleId: String = "",
    @SerialName("sampled_at") val sampledAt: String = "",
    val latitude: Double = 0.0,
    val longitude: Double = 0.0,
    val soc: Double? = null,
    @SerialName("remaining_range") val remainingRange: Double? = null,
    @SerialName("remaining_actual_range") val remainingActualRange: Double? = null,
    val mileage: Double? = null,
    @SerialName("inside_temperature") val insideTemperature: Double? = null,
    @SerialName("outside_temperature") val outsideTemperature: Double? = null
)

@Serializable
data class VehicleSnapshotPage(
    val items: List<VehicleSnapshot> = emptyList(),
    val limit: Int = 0
)
// endregion

// region Active orders & swaps & rewards
@Serializable
data class ActiveServiceOrder(
    @SerialName("order_no") val orderNo: String = "",
    @SerialName("order_type") val orderType: String = "",
    @SerialName("order_status") val orderStatus: String? = null,
    @SerialName("order_status_name") val orderStatusName: String? = null,
    @SerialName("station_key") val stationKey: String? = null,
    @SerialName("station_name") val stationName: String? = null,
    @SerialName("station_address") val stationAddress: String? = null,
    @SerialName("target_battery_cap_level") val targetBatteryCapLevel: Int? = null,
    @SerialName("queue_number") val queueNumber: Int? = null,
    @SerialName("vehicles_ahead") val vehiclesAhead: Int? = null,
    @SerialName("estimated_wait_minutes") val estimatedWaitMinutes: Int? = null,
    @SerialName("estimated_wait_source") val estimatedWaitSource: String? = null,
    @SerialName("queue_status_text") val queueStatusText: String? = null,
    @SerialName("queue_updated_at") val queueUpdatedAt: String? = null,
    @SerialName("order_created_at") val orderCreatedAt: String = "",
    @SerialName("first_seen_at") val firstSeenAt: String = "",
    @SerialName("last_seen_at") val lastSeenAt: String = "",
    @SerialName("baseline_captured_at") val baselineCapturedAt: String? = null
)

@Serializable
data class ActiveServiceOrderPage(
    val items: List<ActiveServiceOrder> = emptyList()
)
// endregion

// region Stations
@Serializable
data class SwapStation(
    @SerialName("station_id") val stationId: String = "",
    @SerialName("station_name") val stationName: String = "",
    @SerialName("station_address") val stationAddress: String? = null,
    val latitude: Double? = null,
    val longitude: Double? = null,
    @SerialName("operator_id") val operatorId: String? = null,
    @SerialName("operator_name") val operatorName: String? = null,
    @SerialName("source_order_no") val sourceOrderNo: String? = null,
    @SerialName("first_seen_at") val firstSeenAt: String = "",
    @SerialName("last_seen_at") val lastSeenAt: String = "",
    @SerialName("updated_at") val updatedAt: String = ""
)

@Serializable
data class SwapStationPage(
    val items: List<SwapStation> = emptyList(),
    val limit: Int = 0,
    val offset: Int = 0
)

@Serializable
data class SwapStationSearchItem(
    @SerialName("station_id") val stationId: String = "",
    val name: String = "",
    val address: String? = null,
    @SerialName("icon_url") val iconUrl: String? = null,
    val latitude: Double? = null,
    val longitude: Double? = null
)

@Serializable
data class SwapStationSearchResult(
    val query: String = "",
    val source: String = "",
    @SerialName("request_id") val requestId: String? = null,
    val stations: List<SwapStationSearchItem> = emptyList()
)

@Serializable
data class NearbyStationsRequest(
    val latitude: Double,
    val longitude: Double
)

@Serializable
data class NearbyStation(
    @SerialName("station_id") val stationId: String = "",
    val name: String? = null,
    val latitude: Double = 0.0,
    val longitude: Double = 0.0,
    @SerialName("straight_line_distance_km") val straightLineDistanceKm: Double = 0.0
)

@Serializable
data class NearbyStationResult(
    val source: String = "",
    val coverage: String = "",
    @SerialName("fetched_at") val fetchedAt: String = "",
    @SerialName("viewport_screen_ratio") val viewportScreenRatio: Double = 0.0,
    @SerialName("viewport_zoom_level") val viewportZoomLevel: Int = 0,
    val stations: List<NearbyStation> = emptyList()
)

@Serializable
data class StationAvailableBatteryDto(
    @SerialName("battery_id") val batteryId: String? = null,
    @SerialName("battery_cap_series") val batteryCapSeries: Int? = null,
    @SerialName("capacity_kwh") val capacityKwh: Double? = null,
    val occupied: Boolean = false,
    @SerialName("production_date") val productionDate: String? = null,
    @SerialName("slot_id") val slotId: Int? = null,
    @SerialName("soc_percent") val socPercent: Double? = null
)

@Serializable
data class StationBatteryReadinessDto(
    @SerialName("slot_id") val slotId: Int? = null,
    @SerialName("battery_cap_series") val batteryCapSeries: Int? = null,
    @SerialName("capacity_kwh") val capacityKwh: Double? = null,
    @SerialName("progress_percent") val progressPercent: Double? = null,
    @SerialName("battery_occupied") val batteryOccupied: Boolean? = null,
    @SerialName("charging_remaining_minutes") val chargingRemainingMinutes: Int? = null,
    @SerialName("charging_time_description") val chargingTimeDescription: String? = null,
    @SerialName("estimated_charge_complete_at") val estimatedChargeCompleteAt: String? = null,
    @SerialName("battery_id") val batteryId: String? = null,
    @SerialName("production_date") val productionDate: String? = null
)

@Serializable
data class StationFeeItemDto(
    val name: String = "",
    val fee: String = "",
    val unit: String = "",
    val currency: String = "¥",
    @SerialName("fee_type") val feeType: String? = null,
    @SerialName("is_total") val isTotal: Boolean = false
)

@Serializable
data class StationFeePeriodDto(
    @SerialName("time_period") val timePeriod: String = "",
    val fees: List<StationFeeItemDto> = emptyList()
)

@Serializable
data class StationLiveQueueDto(
    @SerialName("vehicles_ahead") val vehiclesAhead: Int? = null,
    @SerialName("estimated_wait_minutes") val estimatedWaitMinutes: Int? = null,
    @SerialName("navigation_count") val navigationCount: Int? = null,
    @SerialName("waiting_description") val waitingDescription: String? = null,
    @SerialName("observed_at") val observedAt: String = "",
    @SerialName("upstream_updated_at") val upstreamUpdatedAt: String? = null
)

@Serializable
data class StationStatusTagDto(
    val text: String = "",
    val type: String? = null
)

/** Unified DTO for both `GET /api/v1/stations/nearest` and `GET /api/v1/stations/{id}/live`. */
@Serializable
data class StationLiveResponse(
    @SerialName("station_id") val stationId: String = "",
    @SerialName("station_name") val stationName: String = "",
    @SerialName("straight_line_distance_km") val straightLineDistanceKm: Double? = null,
    @SerialName("captured_at") val capturedAt: String = "",
    @SerialName("available_75_count") val available75Count: Int = 0,
    @SerialName("available_75_batteries") val available75Batteries: List<StationAvailableBatteryDto> = emptyList(),
    @SerialName("battery_readiness") val batteryReadiness: List<StationBatteryReadinessDto> = emptyList(),
    @SerialName("current_fees") val currentFees: List<StationFeeItemDto> = emptyList(),
    @SerialName("fee_periods") val feePeriods: List<StationFeePeriodDto> = emptyList(),
    @SerialName("fee_notices") val feeNotices: List<String> = emptyList(),
    @SerialName("fee_timezone") val feeTimezone: String? = null,
    @SerialName("is_scannable") val isScannable: Boolean? = null,
    @SerialName("status_text") val statusText: String? = null,
    val notification: String? = null,
    @SerialName("status_tags") val statusTags: List<StationStatusTagDto> = emptyList(),
    val queue: StationLiveQueueDto? = null
)

@Serializable
data class StraightLineEnergyRequest(
    val latitude: Double,
    val longitude: Double,
    @SerialName("station_latitude") val stationLatitude: Double? = null,
    @SerialName("station_longitude") val stationLongitude: Double? = null
)

@Serializable
data class TripEnergySummaryDto(
    @SerialName("actual_distance_km") val actualDistanceKm: Double = 0.0,
    @SerialName("consumption_kwh_per_100km") val consumptionKwhPer100km: Double? = null,
    @SerialName("coverage_complete") val coverageComplete: Boolean = false,
    @SerialName("coverage_status") val coverageStatus: String = "",
    @SerialName("included_trip_count") val includedTripCount: Int = 0
)

@Serializable
data class TripEnergyCacheStateDto(
    val status: String = "",
    val stale: Boolean = false,
    val summary: TripEnergySummaryDto? = null
)

@Serializable
data class StraightLineEnergyEstimate(
    @SerialName("station_id") val stationId: String = "",
    @SerialName("straight_line_distance_km") val straightLineDistanceKm: Double = 0.0,
    @SerialName("road_distance_km") val roadDistanceKm: Double? = null,
    @SerialName("road_travel_time_minutes") val roadTravelTimeMinutes: Double? = null,
    @SerialName("estimated_energy_for_straight_line_kwh") val estimatedEnergyKwh: Double? = null,
    @SerialName("distance_kind") val distanceKind: String = "",
    @SerialName("energy_cache") val energyCache: TripEnergyCacheStateDto? = null
)
// endregion

// region Insights, charging, trips, swaps, coupons, check-in
@Serializable
data class EnergyStats(
    val from: String = "",
    val to: String = "",
    @SerialName("swap_count") val swapCount: Int = 0,
    @SerialName("current_month_swap_count") val currentMonthSwapCount: Int = 0,
    @SerialName("current_month_timezone") val currentMonthTimezone: String = "",
    @SerialName("actual_paid_cny_known") val actualPaidCnyKnown: Double = 0.0,
    @SerialName("fee_breakdown_covered_count") val feeBreakdownCoveredCount: Int = 0,
    @SerialName("paid_amount_covered_count") val paidAmountCoveredCount: Int = 0,
    @SerialName("coupon_discount_cny_known") val couponDiscountCnyKnown: Double = 0.0,
    @SerialName("swap_electricity_fee_cny_known") val swapElectricityFeeCnyKnown: Double = 0.0,
    @SerialName("swap_service_fee_cny_known") val swapServiceFeeCnyKnown: Double = 0.0,
    @SerialName("swap_total_fee_cny_known") val swapTotalFeeCnyKnown: Double = 0.0,
    @SerialName("swap_energy_kwh_known") val swapEnergyKwhKnown: Double = 0.0,
    @SerialName("swap_energy_covered_count") val swapEnergyCoveredCount: Int = 0,
    @SerialName("charging_energy_kwh_estimated") val chargingEnergyKwhEstimated: Double? = null,
    @SerialName("charging_energy_kwh_from_power") val chargingEnergyKwhFromPower: Double = 0.0,
    @SerialName("charging_energy_kwh_from_soc") val chargingEnergyKwhFromSoc: Double = 0.0,
    @SerialName("charging_segments_from_power") val chargingSegmentsFromPower: Int = 0,
    @SerialName("charging_segments_from_soc") val chargingSegmentsFromSoc: Int = 0,
    @SerialName("charging_segments_uncovered") val chargingSegmentsUncovered: Int = 0,
    @SerialName("total_energy_kwh_known") val totalEnergyKwhKnown: Double = 0.0,
    @SerialName("swap_energy_share_percent_of_known") val swapEnergySharePercentOfKnown: Double? = null,
    @SerialName("charging_energy_share_percent_of_known") val chargingEnergySharePercentOfKnown: Double? = null,
    @SerialName("energy_coverage_complete") val energyCoverageComplete: Boolean = false,
    @SerialName("charging_sample_count") val chargingSampleCount: Int = 0
)

@Serializable
data class VehicleChargingSample(
    @SerialName("vehicle_id") val vehicleId: String = "",
    @SerialName("sampled_at") val sampledAt: String = "",
    @SerialName("charge_state") val chargeState: Int = 0,
    val soc: Double? = null,
    @SerialName("charging_power") val chargingPower: Double? = null,
    @SerialName("charging_voltage") val chargingVoltage: Double? = null,
    @SerialName("charging_current") val chargingCurrent: Double? = null
)

@Serializable
data class VehicleChargingSamplePage(
    val items: List<VehicleChargingSample> = emptyList(),
    @SerialName("energy_kwh") val energyKwh: Double? = null,
    @SerialName("energy_finalized") val energyFinalized: Boolean = false
)

@Serializable
data class VehicleChargingSession(
    val id: String = "",
    @SerialName("vehicle_id") val vehicleId: String = "",
    @SerialName("started_at") val startedAt: String = "",
    @SerialName("ended_at") val endedAt: String = "",
    @SerialName("duration_seconds") val durationSeconds: Int = 0,
    @SerialName("start_soc") val startSoc: Double? = null,
    @SerialName("end_soc") val endSoc: Double? = null,
    @SerialName("energy_kwh") val energyKwh: Double? = null,
    @SerialName("peak_power_watts") val peakPowerWatts: Double? = null,
    @SerialName("sample_count") val sampleCount: Int = 0
)

@Serializable
data class VehicleChargingSessionPage(
    val items: List<VehicleChargingSession> = emptyList(),
    val limit: Int = 0
)

@Serializable
data class VehicleTripLocation(
    val address: String? = null,
    val city: String? = null,
    val district: String? = null,
    val province: String? = null,
    @SerialName("road_name") val roadName: String? = null,
    val town: String? = null,
    val poi: String? = null,
    val latitude: Double? = null,
    val longitude: Double? = null
)

@Serializable
data class VehicleTrip(
    val id: String = "",
    @SerialName("trip_id") val tripId: String? = null,
    @SerialName("started_at") val startedAt: String = "",
    @SerialName("ended_at") val endedAt: String = "",
    @SerialName("distance_kilometers") val distanceKilometers: Double = 0.0,
    @SerialName("duration_minutes") val durationMinutes: Int = 0,
    @SerialName("average_speed_kph") val averageSpeedKph: Double? = null,
    @SerialName("maximum_speed_kph") val maximumSpeedKph: Double? = null,
    @SerialName("odometer_kilometers") val odometerKilometers: Double? = null,
    @SerialName("energy_consumed_kwh") val energyConsumedKwh: Double? = null,
    @SerialName("average_energy_consumption_kwh_per_100km") val avgConsumptionKwhPer100km: Double? = null,
    @SerialName("rapid_acceleration_count") val rapidAccelerationCount: Int? = null,
    @SerialName("rapid_deceleration_count") val rapidDecelerationCount: Int? = null,
    @SerialName("rapid_swerve_count") val rapidSwerveCount: Int? = null,
    @SerialName("is_combined") val isCombined: Boolean = false,
    @SerialName("start_location") val startLocation: VehicleTripLocation = VehicleTripLocation(),
    @SerialName("end_location") val endLocation: VehicleTripLocation = VehicleTripLocation()
)

@Serializable
data class VehicleTripPage(
    val items: List<VehicleTrip> = emptyList(),
    @SerialName("has_more") val hasMore: Boolean = false,
    @SerialName("next_query_time") val nextQueryTime: Long? = null,
    @SerialName("server_time") val serverTime: Long? = null
)

@Serializable
data class VehicleTripTrackPoint(
    val latitude: Double = 0.0,
    val longitude: Double = 0.0,
    @SerialName("sampled_at") val sampledAt: String = "",
    @SerialName("speed_kph") val speedKph: Double? = null,
    @SerialName("power_consumption") val powerConsumption: Double? = null,
    @SerialName("np_status") val npStatus: Int? = null
)

@Serializable
data class VehicleTripTrack(
    @SerialName("journey_id") val journeyId: String = "",
    val points: List<VehicleTripTrackPoint> = emptyList()
)

@Serializable
data class SwapPaymentItem(
    val name: String = "",
    val amount: Double = 0.0,
    @SerialName("payment_type") val paymentType: Int? = null
)

@Serializable
data class SwapEvent(
    val id: String = "",
    val status: String = "",
    val confidence: String = "",
    @SerialName("occurred_at") val occurredAt: String = "",
    @SerialName("order_no") val orderNo: String? = null,
    @SerialName("order_status_name") val orderStatusName: String? = null,
    @SerialName("station_key") val stationKey: String? = null,
    @SerialName("station_name") val stationName: String? = null,
    @SerialName("station_address") val stationAddress: String? = null,
    @SerialName("exact_energy_kwh") val exactEnergyKwh: Double? = null,
    @SerialName("estimated_energy_kwh") val estimatedEnergyKwh: Double? = null,
    @SerialName("energy_source") val energySource: String = "",
    @SerialName("battery_source") val batterySource: String = "",
    @SerialName("outgoing_battery_id") val outgoingBatteryId: String? = null,
    @SerialName("outgoing_capacity_kwh") val outgoingCapacityKwh: Double? = null,
    @SerialName("outgoing_soc_percent") val outgoingSocPercent: Double? = null,
    @SerialName("outgoing_production_date") val outgoingProductionDate: String? = null,
    @SerialName("incoming_battery_id") val incomingBatteryId: String? = null,
    @SerialName("incoming_capacity_kwh") val incomingCapacityKwh: Double? = null,
    @SerialName("incoming_soc_percent") val incomingSocPercent: Double? = null,
    @SerialName("incoming_production_date") val incomingProductionDate: String? = null,
    @SerialName("price_amount") val priceAmount: Double? = null,
    @SerialName("price_currency") val priceCurrency: String? = null,
    @SerialName("price_description") val priceDescription: String? = null,
    @SerialName("payment_items") val paymentItems: List<SwapPaymentItem> = emptyList(),
    @SerialName("created_at") val createdAt: String = "",
    @SerialName("updated_at") val updatedAt: String = ""
)

@Serializable
data class SwapEventPage(
    val items: List<SwapEvent> = emptyList(),
    val limit: Int = 0,
    val offset: Int = 0
)

@Serializable
data class CouponGroupCount(
    val title: String = "",
    val classification: String? = null,
    val count: Int? = null,
    @SerialName("count_source") val countSource: String = "",
    @SerialName("face_value_cny") val faceValueCny: Int? = null,
    @SerialName("face_value_source") val faceValueSource: String? = null
)

@Serializable
data class AvailableCouponsPage(
    val amount: Int = 0,
    val limit: Int = 0,
    val offset: Int = 0,
    @SerialName("has_more") val hasMore: Boolean = false,
    @SerialName("page_coupon_count") val pageCouponCount: Int? = null,
    @SerialName("total_coupon_count") val totalCouponCount: Int? = null,
    @SerialName("coupon_groups") val couponGroups: List<CouponGroupCount> = emptyList(),
    val coupons: List<JsonObject> = emptyList()
)

@Serializable
data class CheckInOutcome(
    @SerialName("checked_in") val checkedIn: Boolean = false,
    @SerialName("checkin_time") val checkinTime: Long = 0,
    @SerialName("continuous_days") val continuousDays: Int = 0,
    val credit: Int = 0,
    @SerialName("credit_amount") val creditAmount: Int = 0,
    @SerialName("server_time") val serverTime: Long = 0,
    val tip: String = ""
)
// endregion

// region Write actions: vehicle control, swap orders, route planning & send
@Serializable
data class ActionInput(
    val action: String,
    val confirmation: String,
    @SerialName("expand_mirrors") val expandMirrors: Boolean? = null,
    @SerialName("mirror_confirmation") val mirrorConfirmation: String? = null,
    val temperature: Double? = null,
    val recirculation: Int? = null
)

@Serializable
data class ActionOutcome(
    val action: String = "",
    val status: String = "",
    val verified: Boolean = false,
    val mirrors: String? = null
)

@Serializable
data class CreateSwapOrderInput(
    @SerialName("station_id") val stationId: String,
    val confirmation: String = "CREATE SWAP ORDER"
)

@Serializable
data class CreateSwapOrderOutcome(
    @SerialName("order_id") val orderId: String = "",
    @SerialName("station_id") val stationId: String = "",
    @SerialName("requested_battery_cap_level") val requestedBatteryCapLevel: Int = 0,
    @SerialName("battery_cap_level") val batteryCapLevel: Int? = null,
    @SerialName("target_battery_cap_level") val targetBatteryCapLevel: Int? = null,
    @SerialName("ps_resource_model") val psResourceModel: String? = null,
    val latitude: Double = 0.0,
    val longitude: Double = 0.0,
    @SerialName("request_id") val requestId: String? = null,
    @SerialName("scan_request_id") val scanRequestId: String? = null,
    @SerialName("server_time") val serverTime: Long? = null
)

@Serializable
data class SendRouteSwitchOutcome(
    val enabled: Boolean = false,
    @SerialName("expose_send_vehicle_button") val exposeSendVehicleButton: Boolean? = null,
    @SerialName("request_id") val requestId: String? = null,
    @SerialName("server_time") val serverTime: Long? = null
)

@Serializable
data class SendRoutePoiInput(
    val name: String,
    val address: String? = null,
    val latitude: Double,
    val longitude: Double,
    @SerialName("resource_id") val resourceId: String? = null,
    @SerialName("clone_latitude") val cloneLatitude: Double? = null,
    @SerialName("clone_longitude") val cloneLongitude: Double? = null,
    @SerialName("next_point_distance") val nextPointDistance: Int? = null,
    @SerialName("station_type") val stationType: String? = null
)

@Serializable
data class SendRouteDriverInput(
    @SerialName("charge_times") val chargeTimes: Int? = null,
    @SerialName("route_distance") val routeDistance: Int? = null,
    @SerialName("route_driver_duration") val routeDriverDuration: Int? = null
)

@Serializable
data class PlanRouteInput(
    @SerialName("poi_list") val poiList: List<SendRoutePoiInput>,
    @SerialName("include_charge_stops") val includeChargeStops: Boolean? = null
)

@Serializable
data class PlannedRouteStation(
    val name: String = "",
    val address: String? = null,
    @SerialName("distance_desc") val distanceDesc: String? = null,
    @SerialName("duration_desc") val durationDesc: String? = null,
    @SerialName("remain_soc") val remainSoc: Int? = null,
    @SerialName("resource_id") val resourceId: String? = null,
    @SerialName("resource_type") val resourceType: String? = null,
    @SerialName("station_type") val stationType: String = "waypoint"
)

@Serializable
data class PlannedRouteStep(
    val title: String = "",
    val subtitle: String? = null,
    @SerialName("distance_desc") val distanceDesc: String? = null,
    @SerialName("is_poi") val isPoi: Boolean = false,
    @SerialName("is_power_swap_clone") val isPowerSwapClone: Boolean = false,
    @SerialName("remain_soc") val remainSoc: Int? = null,
    @SerialName("resource_id") val resourceId: String? = null,
    @SerialName("resource_type") val resourceType: String? = null,
    @SerialName("risk_msg") val riskMsg: String? = null,
    val tags: List<String> = emptyList()
)

@Serializable
data class PlannedRouteOption(
    @SerialName("route_id") val routeId: String? = null,
    @SerialName("tag_desc") val tagDesc: String? = null,
    @SerialName("drive_distance_desc") val driveDistanceDesc: String? = null,
    @SerialName("drive_duration_desc") val driveDurationDesc: String? = null,
    @SerialName("plan_duration_desc") val planDurationDesc: String? = null,
    @SerialName("charge_desc") val chargeDesc: String? = null,
    @SerialName("charge_duration") val chargeDuration: Int? = null,
    @SerialName("charge_duration_desc") val chargeDurationDesc: String? = null,
    @SerialName("toll_charge_desc") val tollChargeDesc: String? = null,
    @SerialName("has_risk") val hasRisk: Boolean? = null,
    val driver: SendRouteDriverInput? = null,
    @SerialName("poi_list") val poiList: List<SendRoutePoiInput> = emptyList(),
    @SerialName("charge_stations") val chargeStations: List<PlannedRouteStation> = emptyList(),
    val steps: List<PlannedRouteStep> = emptyList()
)

@Serializable
data class PlanRouteOutcome(
    val plans: List<PlannedRouteOption> = emptyList(),
    @SerialName("request_id") val requestId: String? = null,
    @SerialName("server_time") val serverTime: Long? = null,
    @SerialName("toast_msg") val toastMsg: String? = null
)

@Serializable
data class SendRouteInput(
    @SerialName("poi_list") val poiList: List<SendRoutePoiInput>,
    val driver: SendRouteDriverInput? = null,
    @SerialName("route_id") val routeId: String? = null,
    @SerialName("include_charge_stops") val includeChargeStops: Boolean? = null,
    @SerialName("auto_plan") val autoPlan: Boolean? = null
)

@Serializable
data class SendRoutePopup(
    val content: String? = null,
    @SerialName("left_btn_text") val leftBtnText: String? = null,
    @SerialName("left_btn_action") val leftBtnAction: Int? = null,
    @SerialName("right_btn_text") val rightBtnText: String? = null,
    @SerialName("right_btn_action") val rightBtnAction: Int? = null
)

@Serializable
data class PlannedRouteSummary(
    @SerialName("route_id") val routeId: String? = null,
    @SerialName("tag_desc") val tagDesc: String? = null,
    @SerialName("drive_distance_desc") val driveDistanceDesc: String? = null,
    @SerialName("plan_duration_desc") val planDurationDesc: String? = null,
    @SerialName("charge_desc") val chargeDesc: String? = null,
    @SerialName("charge_duration_desc") val chargeDurationDesc: String? = null,
    @SerialName("charge_times") val chargeTimes: Int? = null,
    @SerialName("charge_station_names") val chargeStationNames: List<String> = emptyList(),
    @SerialName("poi_count") val poiCount: Int = 0
)

@Serializable
data class SendRouteOutcome(
    val status: String = "",
    @SerialName("result_code") val resultCode: String = "",
    @SerialName("request_id") val requestId: String? = null,
    @SerialName("server_time") val serverTime: Long? = null,
    @SerialName("toast_msg") val toastMsg: String? = null,
    @SerialName("popup_message") val popupMessage: SendRoutePopup? = null,
    @SerialName("confirmation_token") val confirmationToken: String? = null,
    @SerialName("confirmation_expires_in_seconds") val confirmationExpiresInSeconds: Int? = null,
    @SerialName("planned_route") val plannedRoute: PlannedRouteSummary? = null
)

@Serializable
data class ConfirmSendRouteInput(
    @SerialName("confirmation_token") val confirmationToken: String,
    @SerialName("btn_action") val btnAction: Int
)
// endregion
