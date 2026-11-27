package com.autonavi.app

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import java.net.URLEncoder

/**
 * TMAP 앱 실행.
 *  1순위: TMAP SDK 의 TMapTapi.invokeRoute(HashMap) — 경유지 5곳 + 목적지 1곳을 한 번에 넘김.
 *         SDK jar 는 빌드할 때 app/libs 에 들어가며, 없을 때도 컴파일되도록 리플렉션으로 호출한다.
 *  2순위: tmap://route 링크 — 목적지 1곳만 넘길 수 있어 "다음 배송지"로만 안내.
 */
object TmapLauncher {
    private const val TAG = "TmapLauncher"
    private const val TAPI_CLASS = "com.skt.Tmap.TMapTapi"
    private val TMAP_PACKAGES = listOf("com.skt.tmap.ku", "com.skt.skaf.l001mtm091", "com.skt.Tmap")
    const val STORE_URL = "market://details?id=com.skt.tmap.ku"

    private var tapi: Any? = null
    private var authedKey: String? = null

    val sdkBundled: Boolean by lazy {
        try { Class.forName(TAPI_CLASS); true } catch (e: Throwable) { false }
    }

    /** 앱 시작/키 변경 시 호출. 인증은 비동기라 미리 해둔다. */
    fun init(context: Context, appKey: String?) {
        if (appKey.isNullOrBlank() || !sdkBundled || authedKey == appKey) return
        try {
            val cls = Class.forName(TAPI_CLASS)
            val obj = cls.getConstructor(Context::class.java).newInstance(context.applicationContext)
            cls.getMethod("setSKTMapAuthentication", String::class.java).invoke(obj, appKey)
            tapi = obj
            authedKey = appKey
        } catch (e: Throwable) {
            Log.w(TAG, "TMapTapi init failed", e)
            tapi = null
        }
    }

    fun isTmapInstalled(context: Context): Boolean =
        TMAP_PACKAGES.any { context.packageManager.getLaunchIntentForPackage(it) != null }

    sealed class Result {
        object AllStops : Result()
        data class FirstStopOnly(val place: Place) : Result()
        data class Failed(val reason: String) : Result()
    }

    /** route: 방문 순서대로. 마지막 원소가 목적지, 앞의 최대 5곳이 경유지. */
    fun launch(context: Context, route: List<Place>): Result {
        if (route.isEmpty()) return Result.Failed("안내할 배송지가 없습니다")
        if (!isTmapInstalled(context)) return Result.Failed("TMAP 앱이 설치되어 있지 않습니다")

        val goal = route.last()
        val vias = route.dropLast(1)
        if (vias.size <= Limits.MAX_VIA && invokeWithSdk(goal, vias)) return Result.AllStops

        // SDK 를 못 쓰면 첫 배송지 하나만 링크로 안내
        val next = route.first()
        return if (openUrlScheme(context, next)) Result.FirstStopOnly(next)
        else Result.Failed("TMAP 앱을 열지 못했습니다")
    }

    private fun invokeWithSdk(goal: Place, vias: List<Place>): Boolean {
        val obj = tapi ?: return false
        return try {
            val info = HashMap<String, String>()
            info["rGoName"] = goal.name.ifBlank { "목적지" }
            info["rGoX"] = goal.lon.toString()
            info["rGoY"] = goal.lat.toString()
            if (goal.address.isNotBlank()) info["rGoAddr"] = goal.address
            info["rSOpt"] = "0" // 최적길
            vias.forEachIndexed { i, v ->
                val n = i + 1
                info["rV${n}Name"] = v.name.ifBlank { "경유지$n" }
                info["rV${n}X"] = v.lon.toString()
                info["rV${n}Y"] = v.lat.toString()
                if (v.address.isNotBlank()) info["rV${n}Addr"] = v.address
            }
            val m = obj.javaClass.getMethod("invokeRoute", HashMap::class.java)
            (m.invoke(obj, info) as? Boolean) ?: false
        } catch (e: Throwable) {
            Log.w(TAG, "invokeRoute failed", e)
            false
        }
    }

    private fun openUrlScheme(context: Context, p: Place): Boolean {
        val url = "tmap://route?goalname=${URLEncoder.encode(p.name, "UTF-8")}" +
            "&goalx=${p.lon}&goaly=${p.lat}"
        return try {
            context.startActivity(
                Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
            true
        } catch (e: Exception) {
            false
        }
    }
}
