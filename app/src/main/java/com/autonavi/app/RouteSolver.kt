package com.autonavi.app

import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 인터넷/API 없이도 동작하는 로컬 순서 계산.
 * 배송지가 최대 6곳이라 모든 순서(최대 720가지)를 직선거리로 비교한다.
 */
object RouteSolver {

    fun distanceM(a: Place, b: Place): Double {
        val r = 6_371_000.0
        val dLat = Math.toRadians(b.lat - a.lat)
        val dLon = Math.toRadians(b.lon - a.lon)
        val h = sin(dLat / 2).pow(2) +
            cos(Math.toRadians(a.lat)) * cos(Math.toRadians(b.lat)) * sin(dLon / 2).pow(2)
        return 2 * r * asin(sqrt(h))
    }

    fun bestOrder(start: Place, stops: List<Place>, mode: EndMode): List<Place> {
        if (stops.size <= 1) return stops
        var best: List<Place> = stops
        var bestCost = Double.MAX_VALUE
        permutations(stops) { perm ->
            var cost = 0.0
            var prev = start
            for (p in perm) {
                cost += distanceM(prev, p)
                prev = p
            }
            if (mode == EndMode.RETURN_TO_START) cost += distanceM(prev, start)
            if (cost < bestCost) {
                bestCost = cost
                best = perm.toList()
            }
        }
        return best
    }

    private fun permutations(items: List<Place>, visit: (List<Place>) -> Unit) {
        val arr = items.toMutableList()
        fun go(k: Int) {
            if (k == arr.size) {
                visit(arr); return
            }
            for (i in k until arr.size) {
                arr[k] = arr[i].also { arr[i] = arr[k] }
                go(k + 1)
                arr[k] = arr[i].also { arr[i] = arr[k] }
            }
        }
        go(0)
    }
}
