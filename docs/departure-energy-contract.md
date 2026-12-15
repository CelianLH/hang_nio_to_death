# Departure forecast v1 implementation contract

Branch: feature/power_consumption_forecast, based on feature/enhancement at fb5b17225e23d01a634ed0527b1a3e56159ca3bd. First release scope: iOS + backend, no Android changes or writes to vehicle. Feature disabled server-side by default. No unrelated changes to planning/route sending, swapping, API auth, vehicle account, logging or persistent backend storage.

## Wire API

An authenticated read-only calculation, POST /api/v1/vehicle/route/energy-preview, using the same authorize() as /plan. Env NIO_DEPARTURE_ENERGY_ENABLED=1 or true to enable (otherwise existing ApiError 404 with code departure_forecast_disabled). Bounded payload, reject unknown/malformed/implausible input. No map call or vehicle state read; selected official route summary is already in the plan. Request (snake_case except unit names below); all floats JSON finite.

    {
      "request_id": "client nonce string, up to 96 chars",
      "departure_at": "RFC3339 timestamp, with time zone",
      "route": {
        "route_id": "selected route's ID, optional string when absent",
        "source": "nio_summary",
        "distance_m": 123456,
        "duration_s": 7200,
        "segments": []
      },
      "vehicle": {
        "mass_kg": 2200, "payload_kg": 0, "rolling_coefficient": 0.010,
        "cd_area_m2": 0.65, "accessory_cd_area_m2": 0,
        "drive_efficiency": 0.9, "regen_efficiency": 0.65,
        "max_accepted_regen_kw": 35, "base_aux_kw": 0.5,
        "climate_mode": "auto", "heat_below_c": 10, "cool_above_c": 20,
        "parked_minutes": null, "preconditioned": false
      },
      "weather": {
        "temperature_c": null,
        "fetch_weather": false,
        "points": []
      }
    }

All fields in vehicle can define explicit generic **scenario assumptions**; client sends all required numeric defaults above or validated edits. parked_minutes optional or null. Do not imply these are measured or factory ET5T values, inferred tire Crr, or SOH. mass_kg excludes payload. Optional setup metadata (vehicle name/tire labels/roofbox labels) stays local and is never sent. climate_mode auto/off/heat/cool. Provider temperature points optional only when explicit user opt-in (weather.fetch_weather=true), at most 3 with latitude, longitude, offset_s integer relative to departure. Manual temperature takes precedence, no network in manual/off cases. Provider only if separate server env NIO_DEPARTURE_WEATHER_ENABLED enabled and consent; fixed HTTPS official provider, coarse coordinates, deadlines/status freshness; no IDs or permanently stored data. Missing/failed weather does not block coarse scenario, it adds an explicit label, never 0 degrees.

route.source values nio_summary | road_segments. Summary requires exact numeric planned distance and driving duration (NOT all-trip charge/stop time). The live NIO planner reports `summary.drive_distance` in metres and `summary.plan_driver_duration` in seconds; pass through the seconds without multiplying by 60. Do not include `plan_charge_duration` or use `total_route_duration` for driving. Summary contains no route-shape deductions. road_segments is optional future/supplied geometry path with <=256 ordered rows, same total distance/duration tolerance, fields distance_m, duration_s, optional speed_limit_kph, elevation_delta_m, heading_deg, headwind_kph, temperature_c, signal_count (need explicit visibility). Segment inputs are caller-supplied planned values; label quality accordingly. Do not synthesize lights, limit or grade from origin/destination, do not call alternate routing tier silently.

    {
      "request_id": "...",
      "route_id": "..." or null,
      "departure_at": "same RFC3339 instant",
      "status": "scenario_estimate" or "insufficient_data",
      "route_source": "nio_summary" or "road_segments",
      "estimate_kwh": 19.1 or null,
      "low_kwh": 15.6 or null,
      "high_kwh": 24.1 or null,
      "breakdown": { "rolling_kwh": ..., "aero_kwh": ..., "grade_kwh": ... or null, "signals_kwh": ... or null, "cabin_kwh": ... or null, "other_kwh": ... } or null,
      "weather_source": "manual" or "open_meteo" or "segment_input" or "unavailable",
      "temperature_c": numeric/trip representative or null,
      "weather_fetched_at": "RFC3339" or null (not falsely a forecast model issue time),
      "missing_inputs": ["road_geometry", "road_speed_limits", "elevation", "traffic_lights", "temperature", "wind"...],
      "calibrated": false
    }

Scenarios are not confidence intervals or recharge/safety decisions; no absolute arrival SOC without valid fresh pack. Show Chinese status labels, separate ordinary send flow, and cancel/invalidate on route ID/content, departure, weather opt-in/manual input, settings, or sheet dismissal; discard delayed A->B->A responses using nonce/generation. No automatic send/enrichment on route open. Handle 404 backend older/disabled and separate missing fields/live fails. Weather times compare using instant not localized text. API returns only estimate, aggregate metadata; never route coordinates in response or logs.

## Try it on iOS

Use a test backend with `API_KEY` and `NIO_DEPARTURE_ENERGY_ENABLED=1`. The separate `NIO_DEPARTURE_WEATHER_ENABLED=1` switch only allows the optional Open-Meteo lookup. The iOS sheet still requires a manual request and explicit weather choice each time, with up to three points rounded to 0.1°. Manual air temperature always works without an external weather request.

In **发送路线到车机**, choose an existing NIO plan, then **预估耗电**. This button does not send the plan. The plan must contain numeric driving time and distance. Edit **车辆与载荷**, select departure time, then calculate. A date change does not ask NIO to replan; it reuses the chosen plan and changes the weather timing if requested. Vehicle name and tire notes stay local and do not supply calibrated drag or rolling resistance.

Scenario output is an engineering estimate, not a calibrated confidence interval or a remaining range guarantee. This initial NIO path currently passes summary distance and drive time, not real per-road speed limits, traffic signals, elevation or wind. The calculation contract accepts complete road segments for future verified sources. No straight-line geometry or guessed road properties are used. Existing send-to-car actions and Android are out of scope.
