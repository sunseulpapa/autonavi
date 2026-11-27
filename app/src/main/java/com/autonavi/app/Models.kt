package com.autonavi.app

import org.json.JSONArray
import org.json.JSONObject

/** 위도(lat)/경도(lon)는 WGS84. TMAP API의 X=경도, Y=위도. */
data class Place(
    val id: String,
    val name: String,
    val address: String,
    val lat: Double,
    val lon: Double,
) {
    fun toJson(): JSONObject = JSONObject()
        .put("id", id).put("name", name).put("address", address)
        .put("lat", lat).put("lon", lon)

    companion object {
        fun fromJson(o: JSONObject) = Place(
            id = o.getString("id"),
            name = o.getString("name"),
            address = o.optString("address"),
            lat = o.getDouble("lat"),
            lon = o.getDouble("lon"),
        )

        fun listToJson(list: List<Place>): String =
            JSONArray().apply { list.forEach { put(it.toJson()) } }.toString()

        fun listFromJson(s: String?): List<Place> {
            if (s.isNullOrBlank()) return emptyList()
            return try {
                val arr = JSONArray(s)
                (0 until arr.length()).map { fromJson(arr.getJSONObject(it)) }
            } catch (e: Exception) {
                emptyList()
            }
        }
    }
}

enum class EndMode(val label: String) {
    LAST_STOP("마지막 배송지에서 끝"),
    RETURN_TO_START("출발지로 복귀"),
}

/** 최적화 결과. stops 는 방문 순서대로(LAST_STOP 모드면 마지막이 종점). */
data class PlanResult(
    val stops: List<Place>,
    val totalTimeSec: Int? = null,
    val totalDistanceM: Int? = null,
    val usedTmapApi: Boolean = false,
    val note: String? = null,
)

object Limits {
    /** TMAP 앱에 넘길 수 있는 경유지 최대 개수 (TMapTapi.invokeRoute rV1~rV5) */
    const val MAX_VIA = 5

    fun maxStops(mode: EndMode) = when (mode) {
        EndMode.LAST_STOP -> MAX_VIA + 1        // 경유지 5 + 목적지 1
        EndMode.RETURN_TO_START -> MAX_VIA      // 목적지가 출발지라 배송지는 경유지 5곳까지
    }
}
