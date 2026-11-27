package com.autonavi.app

/**
 * 순서 계산:
 *  - 출발지 복귀: 종점=출발지로 두고 TMAP 최적화 API 1회
 *  - 마지막 배송지에서 끝: 직선거리 완전탐색으로 종점을 고른 뒤, 나머지 순서를 TMAP 최적화 API 1회
 * API 키가 없거나 실패하면 직선거리 결과를 그대로 쓴다.
 */
object RoutePlanner {

    suspend fun plan(appKey: String?, start: Place, stops: List<Place>, mode: EndMode): PlanResult {
        val local = RouteSolver.bestOrder(start, stops, mode)
        if (stops.isEmpty()) return PlanResult(emptyList())

        val (end, vias) = when (mode) {
            EndMode.RETURN_TO_START -> start to local
            EndMode.LAST_STOP -> local.last() to local.dropLast(1)
        }
        // 경유지가 1곳 이하면 순서가 정해져 있으므로 API 호출 불필요 (무료 사용량 절약)
        if (appKey.isNullOrBlank() || vias.size < 2) {
            return PlanResult(
                stops = local,
                note = if (appKey.isNullOrBlank()) "API 키가 없어 직선거리 기준으로 계산했습니다" else null,
            )
        }
        return try {
            val r = TmapApi.optimize(appKey, start, end, vias)
            val ordered = if (mode == EndMode.LAST_STOP) r.stops + end else r.stops
            r.copy(stops = ordered)
        } catch (e: Exception) {
            PlanResult(
                stops = local,
                note = "TMAP 최적화 실패(${e.message}), 직선거리 기준으로 계산했습니다",
            )
        }
    }
}
