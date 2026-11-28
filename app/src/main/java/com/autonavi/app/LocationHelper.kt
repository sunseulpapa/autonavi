package com.autonavi.app

import android.annotation.SuppressLint
import android.content.Context
import android.location.Location
import android.location.LocationManager
import android.os.Build
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

object LocationHelper {
    /** 권한은 호출 전에 받아둘 것. 실패 시 null. */
    @SuppressLint("MissingPermission")
    suspend fun current(context: Context): Place? {
        val lm = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
        val candidates = buildList {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) add(LocationManager.FUSED_PROVIDER)
            add(LocationManager.NETWORK_PROVIDER)
            add(LocationManager.GPS_PROVIDER)
        }
        val providers = candidates
            .filter { runCatching { lm.isProviderEnabled(it) }.getOrDefault(false) }

        var loc: Location? = null
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            for (p in providers) {
                loc = withTimeoutOrNull(8_000) {
                    suspendCancellableCoroutine<Location?> { cont ->
                        lm.getCurrentLocation(p, null, context.mainExecutor) { cont.resume(it) }
                    }
                }
                if (loc != null) break
            }
        }
        if (loc == null) {
            loc = providers.mapNotNull { runCatching { lm.getLastKnownLocation(it) }.getOrNull() }
                .maxByOrNull { it.time }
        }
        return loc?.let { Place("current", "현재 위치", "", it.latitude, it.longitude) }
    }
}
