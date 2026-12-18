package com.woocurlee.bookview.service

import com.woocurlee.bookview.domain.BookshelfEntry
import com.woocurlee.bookview.domain.Status
import com.woocurlee.bookview.dto.MonthlyReadCount
import com.woocurlee.bookview.dto.ReadingYearTab
import com.woocurlee.bookview.dto.YearlyReadCount
import com.woocurlee.bookview.repository.BookshelfRepository
import java.time.LocalDate
import java.time.LocalDateTime
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.mockito.BDDMockito.given
import org.mockito.Mock
import org.mockito.junit.jupiter.MockitoExtension

@ExtendWith(MockitoExtension::class)
class BookshelfServiceTest {
    @Mock lateinit var bookshelfRepository: BookshelfRepository

    private lateinit var bookshelfService: BookshelfService

    private val today = LocalDate.of(2026, 3, 15)

    @BeforeEach
    fun setUp() {
        bookshelfService = BookshelfService(bookshelfRepository)
    }

    @Test
    fun `이번 달과 올해 권수는 완독일 기준으로 집계한다`() {
        val stats =
            statsOf(
                listOf(
                    entry("2026-03-01"),
                    entry("2026-03-31"),
                    entry("2026-02-28"),
                    entry("2025-03-15"),
                ),
            )

        assertThat(stats.thisMonthCount).isEqualTo(2)
        assertThat(stats.thisYearCount).isEqualTo(3)
        assertThat(stats.totalCount).isEqualTo(4)
    }

    @Test
    fun `월별 추이는 연도를 넘어 최근 12개월을 오래된 달부터 0을 채워 반환한다`() {
        val stats =
            statsOf(
                listOf(entry("2025-04-30"), entry("2025-12-01"), entry("2026-03-02"), entry("2025-03-31")),
            )

        assertThat(stats.monthly).hasSize(12)
        assertThat(stats.monthly.first()).isEqualTo(MonthlyReadCount(2025, 4, 1))
        assertThat(stats.monthly).contains(MonthlyReadCount(2025, 12, 1), MonthlyReadCount(2026, 1, 0))
        assertThat(stats.monthly.last()).isEqualTo(MonthlyReadCount(2026, 3, 1))
    }

    @Test
    fun `연도별 합계는 기록이 있는 연도만 최신순으로 반환한다`() {
        val stats =
            statsOf(
                listOf(entry("2023-05-01"), entry("2026-01-01"), entry("2026-02-01")),
            )

        assertThat(stats.yearly).containsExactly(YearlyReadCount(2026, 2), YearlyReadCount(2023, 1))
    }

    @Test
    fun `같은 책을 재독하면 완독 기록마다 1권으로 센다`() {
        val stats =
            statsOf(
                listOf(entry("2026-03-01", isbn = "same"), entry("2026-03-10", isbn = "same")),
            )

        assertThat(stats.thisMonthCount).isEqualTo(2)
    }

    @Test
    fun `완독 기록이 없으면 12개월 모두 0이고 연도별은 비어 있다`() {
        val stats = statsOf(emptyList())

        assertThat(stats.totalCount).isZero()
        assertThat(stats.monthly).hasSize(12).allMatch { it.count == 0 }
        assertThat(stats.yearly).isEmpty()
    }

    @Test
    fun `유저 통계 조회는 읽는 중인 책을 제외한다`() {
        given(bookshelfRepository.findByUserIdAndStatusOrderByCreatedAtDesc("google-1", Status.ACTIVE))
            .willReturn(listOf(entry("2026-03-01"), entry(null)))

        val stats = bookshelfService.getReadingStats("google-1")

        assertThat(stats.totalCount).isEqualTo(1)
    }

    @Test
    fun `연도 탭은 전체와 최신 연도순이고 독서 중은 전체와 올해에만 센다`() {
        val stats =
            statsOf(
                finished = listOf(entry("2023-05-01"), entry("2026-01-01"), entry("2025-12-31")),
                reading = listOf(entry(null, startedAt = "2025-11-01"), entry(null)),
            )

        assertThat(stats.yearTabs).containsExactly(
            ReadingYearTab(null, 3, 2),
            ReadingYearTab(2026, 1, 2),
            ReadingYearTab(2025, 1, null),
            ReadingYearTab(2023, 1, null),
        )
    }

    @Test
    fun `올해 완독이 없어도 올해 탭은 있고 독서 중은 통계 합계에 넣지 않는다`() {
        val stats = statsOf(finished = listOf(entry("2025-01-01")), reading = listOf(entry(null)))

        assertThat(stats.yearTabs).contains(ReadingYearTab(2026, 0, 1))
        assertThat(stats.thisYearCount).isZero()
        assertThat(stats.totalCount).isEqualTo(1)
    }

    @Test
    fun `최근 활동은 완독일, 시작일, 등록일 순으로 있는 날짜를 기준으로 최신순 정렬한다`() {
        val bookshelf =
            BookshelfData(
                reading =
                    listOf(
                        entry(null, title = "시작일", startedAt = "2026-03-05"),
                        entry(null, title = "등록일", createdAt = "2026-03-07T10:00:00"),
                    ),
                finished =
                    listOf(
                        entry("2026-03-06", title = "완독일", startedAt = "2026-01-01"),
                        entry("2020-01-01", title = "나중에 등록한 옛 기록", createdAt = "2026-03-14T10:00:00"),
                    ),
            )

        val recent = bookshelfService.getRecentReadings(bookshelf)

        assertThat(recent.map { it.bookTitle })
            .containsExactly("등록일", "완독일", "시작일", "나중에 등록한 옛 기록")
        assertThat(recent.map { it.finishedAt })
            .containsExactly(null, LocalDate.parse("2026-03-06"), null, LocalDate.parse("2020-01-01"))
    }

    @Test
    fun `최근 활동은 12권까지만 반환한다`() {
        val finished = (1..15).map { entry("2026-01-%02d".format(it)) }

        val recent = bookshelfService.getRecentReadings(BookshelfData(emptyList(), finished))

        assertThat(recent).hasSize(12)
        assertThat(recent.first().finishedAt).isEqualTo(LocalDate.parse("2026-01-15"))
    }

    private fun statsOf(
        finished: List<BookshelfEntry>,
        reading: List<BookshelfEntry> = emptyList(),
    ) = bookshelfService.calculateReadingStats(BookshelfData(reading, finished), today)

    private fun entry(
        finishedAt: String?,
        isbn: String = "isbn",
        title: String = "책",
        startedAt: String? = null,
        createdAt: String = "2026-01-01T00:00:00",
    ) = BookshelfEntry(
        userId = "google-1",
        bookTitle = title,
        bookAuthor = "저자",
        bookThumbnail = null,
        bookIsbn = isbn,
        startedAt = startedAt?.let(LocalDate::parse),
        finishedAt = finishedAt?.let(LocalDate::parse),
        createdAt = LocalDateTime.parse(createdAt),
    )
}
