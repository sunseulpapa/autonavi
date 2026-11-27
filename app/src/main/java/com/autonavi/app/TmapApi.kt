package com.autonavi.app

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class TmapApiException(message: String) : Exception(message)

/** SK open API (TMAP) REST 호출. 문서: https://tmap-skopenapi.readme.io */
object TmapApi {
    private const val BASE = "https://apis.openapi.sk.com/tmap"

    /** 장소/주소 통합 검색 (POI 검색). */
    suspend fun searchPlaces(appKey: String, keyword: String, near: Place?): List<Place> =
        withContext(Dispatchers.IO) {
            val q = StringBuilder("$BASE/pois?version=1&count=10")
                .append("&reqCoordType=WGS84GEO&resCoordType=WGS84GEO")
                .append("&searchKeyword=").append(URLEncoder.encode(keyword, "UTF-8"))
            if (near != null) {
                q.append("&centerLon=").append(near.lon).append("&centerLat=").append(near.lat)
            }
            val body = request("GET", q.toString(), appKey, null) ?: return@withContext emptyList()
            val pois = JSONObject(body).optJSONObject("searchPoiInfo")
                ?.optJSONObject("pois")?.optJSONArray("poi") ?: return@withContext emptyList()
            (0 until pois.length()).mapNotNull { i -> parsePoi(pois.getJSONObject(i)) }
        }

    private fun parsePoi(p: JSONObject): Place? {
        // 입구 좌표(front*)가 길안내에 더 정확. 없으면 중심 좌표(noor*)
        val lat = p.optString("frontLat").toDoubleOrNull()?.takeIf { it != 0.0 }
            ?: p.optString("noorLat").toDoubleOrNull() ?: return null
        val lon = p.optString("frontLon").toDoubleOrNull()?.takeIf { it != 0.0 }
            ?: p.optString("noorLon").toDoubleOrNull() ?: return null
        val addr = listOf("upperAddrName", "middleAddrName", "lowerAddrName", "detailAddrName")
            .map { p.optString(it) }.filter { it.isNotBlank() }.joinToString(" ")
        val road = p.optJSONObject("newAddressList")?.optJSONArray("newAddress")
            ?.optJSONObject(0)?.optString("fullAddressRoad").orEmpty()
        return Place(
            id = p.optString("id").ifBlank { "$lat,$lon" },
            name = p.optString("name"),
            address = road.ifBlank { addr },
            lat = lat, lon = lon,
        )
    }

    /**
     * 경유지 순서 최적화 10 (routeOptimization10).
     * 종점(end)은 필수. vias 는 1~10개. 반환: 최적 순서의 vias + 총 시간/거리.
     */
    suspend fun optimize(appKey: String, start: Place, end: Place, vias: List<Place>): PlanResult =
        withContext(Dispatchers.IO) {
            require(vias.isNotEmpty() && vias.size <= 10)
            val viaArr = JSONArray()
            vias.forEachIndexed { i, v ->
                viaArr.put(
                    JSONObject()
                        .put("viaPointId", "v$i")
                        .put("viaPointName", v.name.take(30))
                        .put("viaX", v.lon.toString())
                        .put("viaY", v.lat.toString())
                )
            }
            val req = JSONObject()
                .put("reqCoordType", "WGS84GEO")
                .put("resCoordType", "WGS84GEO")
                .put("startName", start.name.take(30))
                .put("startX", start.lon.toString())
                .put("startY", start.lat.toString())
                .put("startTime", SimpleDateFormat("yyyyMMddHHmm", Locale.KOREA).format(Date()))
                .put("endName", end.name.take(30))
                .put("endX", end.lon.toString())
                .put("endY", end.lat.toString())
                .put("searchOption", "0")
                .put("viaPoints", viaArr)

            val body = request(
                "POST", "$BASE/routes/routeOptimization10?version=1", appKey, req.toString()
            ) ?: throw TmapApiException("경로 최적화 응답이 비어 있습니다")
            val json = JSONObject(body)

            // features 중 Point 타입 + pointType "B*" 가 경유지 (index 순서 = 방문 순서)
            val features = json.optJSONArray("features") ?: JSONArray()
            val ordered = mutableListOf<Pair<Int, Int>>() // (index, via 원래 번호)
            for (i in 0 until features.length()) {
                val f = features.getJSONObject(i)
                if (f.optJSONObject("geometry")?.optString("type") != "Point") continue
                val props = f.optJSONObject("properties") ?: continue
                if (!props.optString("pointType").startsWith("B")) continue
                val id = props.optString("viaPointId")
                val viaIdx = id.removePrefix("v").toIntOrNull() ?: continue
                val index = props.optString("index").toIntOrNull() ?: i
                if (ordered.none { it.second == viaIdx }) ordered.add(index to viaIdx)
            }
            val result = ordered.sortedBy { it.first }.map { vias[it.second] }.toMutableList()
            vias.forEach { if (it !in result) result.add(it) } // 혹시 빠진 곳은 뒤에

            val props = json.optJSONObject("properties")
            PlanResult(
                stops = result,
                totalTimeSec = props?.optString("totalTime")?.toIntOrNull(),
                totalDistanceM = props?.optString("totalDistance")?.toIntOrNull(),
                usedTmapApi = true,
            )
        }

    /** 응답 본문. 검색 결과 없음(204)은 null. */
    private fun request(method: String, url: String, appKey: String, jsonBody: String?): String? {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 10_000
            readTimeout = 15_000
            setRequestProperty("appKey", appKey)
            setRequestProperty("Accept", "application/json")
            if (jsonBody != null) {
                doOutput = true
                setRequestProperty("Content-Type", "application/json")
            }
        }
        try {
            if (jsonBody != null) conn.outputStream.use { it.write(jsonBody.toByteArray()) }
            val code = conn.responseCode
            if (code == 204) return null
            if (code !in 200..299) {
                val err = conn.errorStream?.bufferedReader()?.use { it.readText() }.orEmpty()
                val msg = try {
                    JSONObject(err).optJSONObject("error")?.optString("message")
                } catch (e: Exception) { null }
                throw TmapApiException(
                    when (code) {
                        401, 403 -> "API 키가 올바르지 않거나 사용 권한이 없습니다 ($code)"
                        429 -> "오늘 무료 사용량을 넘었습니다 (429)"
                        else -> "TMAP API 오류 $code ${msg ?: ""}".trim()
                    }
                )
            }
            return conn.inputStream.bufferedReader().use { it.readText() }.ifBlank { null }
        } finally {
            conn.disconnect()
        }
    }
}
