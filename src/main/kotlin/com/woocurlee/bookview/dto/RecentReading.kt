package com.woocurlee.bookview.dto

import java.time.LocalDate

/**
 * 프로필의 '최근 활동'에 보여줄 책장 기록.
 * @property finishedAt 완독일 — null이면 "읽는 중"
 */
data class RecentReading(
    val bookTitle: String,
    val bookThumbnail: String?,
    val finishedAt: LocalDate?,
)
