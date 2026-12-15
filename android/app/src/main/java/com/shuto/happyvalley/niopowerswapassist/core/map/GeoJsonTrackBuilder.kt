package com.shuto.happyvalley.niopowerswapassist.core.map

import com.shuto.happyvalley.niopowerswapassist.core.domain.LatLon
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

object GeoJsonTrackBuilder {

    fun lineStringFeatureCollection(points: List<LatLon>): String {
        val valid = points.filter { it.isValid }
        val features: JsonArray = buildJsonArray {
            if (valid.size >= 2) {
                add(buildJsonObject {
                    put("type", "Feature")
                    put("properties", buildJsonObject { })
                    put("geometry", buildJsonObject {
                        put("type", "LineString")
                        put("coordinates", buildJsonArray {
                            valid.forEach { pt ->
                                add(buildJsonArray {
                                    add(JsonPrimitive(pt.longitude))
                                    add(JsonPrimitive(pt.latitude))
                                })
                            }
                        })
                    })
                })
            }
        }
        return featureCollectionJson(features)
    }

    fun pinFeatureCollection(pin: MapPin): String {
        val features = buildJsonArray {
            if (pin.position.isValid) {
                add(buildJsonObject {
                    put("type", "Feature")
                    put("properties", buildJsonObject {
                        put("title", pin.title)
                    })
                    put("geometry", buildJsonObject {
                        put("type", "Point")
                        put("coordinates", buildJsonArray {
                            add(JsonPrimitive(pin.position.longitude))
                            add(JsonPrimitive(pin.position.latitude))
                        })
                    })
                })
            }
        }
        return featureCollectionJson(features)
    }

    private fun featureCollectionJson(features: JsonArray): String {
        val root: JsonObject = buildJsonObject {
            put("type", "FeatureCollection")
            put("features", features)
        }
        return root.toString()
    }
}
