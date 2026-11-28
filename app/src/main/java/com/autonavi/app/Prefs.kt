package com.autonavi.app

import android.content.Context
import org.json.JSONObject

class Prefs(context: Context) {
    private val sp = context.getSharedPreferences("autonavi", Context.MODE_PRIVATE)

    var appKey: String
        get() = sp.getString("appKey", "").orEmpty()
        set(v) = sp.edit().putString("appKey", v.trim()).apply()

    var endMode: EndMode
        get() = runCatching { EndMode.valueOf(sp.getString("endMode", null)!!) }
            .getOrDefault(EndMode.LAST_STOP)
        set(v) = sp.edit().putString("endMode", v.name).apply()

    var stops: List<Place>
        get() = Place.listFromJson(sp.getString("stops", null))
        set(v) = sp.edit().putString("stops", Place.listToJson(v)).apply()

    /** "먼저 방문" 고정한 배송지 */
    var firstIds: Set<String>
        get() = sp.getStringSet("firstIds", emptySet()).orEmpty()
        set(v) = sp.edit().putStringSet("firstIds", v).apply()

    var doneIds: Set<String>
        get() = sp.getStringSet("doneIds", emptySet()).orEmpty()
        set(v) = sp.edit().putStringSet("doneIds", v).apply()

    /** null 이면 "현재 위치" */
    var fixedStart: Place?
        get() = sp.getString("start", null)?.let { runCatching { Place.fromJson(JSONObject(it)) }.getOrNull() }
        set(v) = sp.edit().putString("start", v?.toJson()?.toString()).apply()
}
