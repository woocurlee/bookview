package com.woocurlee.bookview.dto

/** 특정 월의 완독 권수 */
data class MonthlyReadCount(
    val year: Int,
    val month: Int, // 1-12
    val count: Int,
)

/** 특정 연도의 완독 권수 */
data class YearlyReadCount(
    val year: Int,
    val count: Int,
)

/**
 * 연도별 탭 하나의 권수.
 * @property year null이면 전체 기간
 * @property readingCount 독서 중 권수. '독서 중'은 현재 상태라 전체와 올해 탭에만 있고, 나머지 연도는 null
 */
data class ReadingYearTab(
    val year: Int?,
    val finishedCount: Int,
    val readingCount: Int?,
)

/**
 * 독서 통계. 재독은 완독 기록마다 1권으로 센다.
 * @property monthly 최근 12개월 추이 (오래된 달 → 이번 달, 완독이 없는 달은 0)
 * @property yearly 완독 기록이 있는 연도별 합계 (최신 연도순)
 * @property yearTabs 연도 선택 탭 (전체 → 최신 연도순, 올해는 완독이 없어도 포함)
 */
data class ReadingStats(
    val thisMonthCount: Int,
    val thisYearCount: Int,
    val totalCount: Int,
    val monthly: List<MonthlyReadCount>,
    val yearly: List<YearlyReadCount>,
    val yearTabs: List<ReadingYearTab>,
)
