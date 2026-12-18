package com.woocurlee.bookview.controller

import com.woocurlee.bookview.domain.BookshelfEntry
import com.woocurlee.bookview.domain.Status
import com.woocurlee.bookview.domain.User
import com.woocurlee.bookview.repository.BookshelfRepository
import com.woocurlee.bookview.service.ReviewLikeService
import com.woocurlee.bookview.service.ReviewService
import com.woocurlee.bookview.service.ReviewStats
import com.woocurlee.bookview.service.UserService
import java.time.LocalDate
import java.time.ZoneId
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.mockito.BDDMockito.given
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication
import org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity
import org.springframework.test.context.bean.override.mockito.MockitoBean
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.springframework.test.web.servlet.setup.DefaultMockMvcBuilder
import org.springframework.test.web.servlet.setup.MockMvcBuilders
import org.springframework.web.context.WebApplicationContext

/** 컨트롤러부터 템플릿까지 실제로 렌더링해 본인/타인 화면의 노출 범위를 확인한다. (DB 접근은 모두 목) */
@SpringBootTest
class ProfilePageRenderingTest {
    @Autowired lateinit var context: WebApplicationContext

    @MockitoBean lateinit var userService: UserService

    @MockitoBean lateinit var reviewService: ReviewService

    @MockitoBean lateinit var reviewLikeService: ReviewLikeService

    @MockitoBean lateinit var bookshelfRepository: BookshelfRepository

    private lateinit var mockMvc: MockMvc

    private val owner =
        User(googleId = "g-owner", nickname = "owner", isNicknameSet = true, email = "owner@example.com")
    private val today = LocalDate.now(ZoneId.of("Asia/Seoul"))

    @BeforeEach
    fun setUp() {
        mockMvc =
            MockMvcBuilders
                .webAppContextSetup(context)
                .apply<DefaultMockMvcBuilder>(springSecurity())
                .build()
        given(userService.findByNickname("owner")).willReturn(owner)
        given(userService.findByGoogleId("g-owner")).willReturn(owner)
        given(reviewService.getReviewsByUserId("g-owner")).willReturn(emptyList())
        given(reviewService.getReviewsByUserIdIncludingBlocked("g-owner")).willReturn(emptyList())
        given(reviewService.calculateStats(emptyList())).willReturn(ReviewStats(avgRating = "0.0", totalLikes = 0))
        given(reviewLikeService.getLikedReviewIdsOrEmpty(emptyList(), null)).willReturn(emptySet())
        given(reviewLikeService.getLikedReviewIdsOrEmpty(emptyList(), "g-owner")).willReturn(emptySet())
        givenBooks(
            entry("올해 완독한 책", finishedAt = today),
            entry("예전에 완독한 책", finishedAt = today.minusYears(2)),
            entry("<b>읽는 책</b>", finishedAt = null),
        )
    }

    @Test
    fun `타인 프로필은 올해 완독, 연도별 권수, 최근 활동과 책장 필터를 보여준다`() {
        val html = render("/u/owner", loggedIn = false)

        assertProfileStats(html)
        assertThat(html).contains("id=\"tabShelfBtn\"", "id=\"shelfBadge\"", "/js/bookshelf.js")
        assertThat(html).doesNotContain("owner@example.com")
    }

    @Test
    fun `본인 프로필은 같은 통계를 보여주되 읽은 책 탭과 책장은 없다`() {
        val html = render("/u/owner", loggedIn = true)

        assertProfileStats(html)
        assertThat(html).doesNotContain("id=\"tabShelfBtn\"", "id=\"shelfBadge\"", "/js/bookshelf.js")
    }

    @Test
    fun `책장 기록이 없으면 연도별 권수와 최근 활동을 숨긴다`() {
        givenBooks()

        val html = render("/u/owner", loggedIn = false)

        assertThat(html).contains("올해 0권 완독")
        assertThat(html).doesNotContain("id=\"profileYears\"", "id=\"recentReadings\"")
    }

    @Test
    fun `책장 페이지는 배지와 연도 필터 스크립트를 포함한다`() {
        val html = render("/bookshelf", loggedIn = true)

        assertThat(html).contains("id=\"shelfBadge\"", "/js/reading-year.js", "\"yearTabs\":[{")
    }

    private fun assertProfileStats(html: String) {
        assertThat(html).contains("올해 1권 완독", "id=\"profileYears\"", "id=\"recentReadings\"", "/js/reading-year.js")
        assertThat(html).containsPattern(
            "data-action=\"reading-year\"\\s+data-finished=\"2\" data-reading=\"1\"\\s+aria-pressed=\"true\"",
        )
        assertThat(html).contains("data-year=\"${today.year}\" data-finished=\"1\" data-reading=\"1\"")
        // 지난 연도에는 독서 중 권수를 내려주지 않는다
        assertThat(
            html,
        ).containsPattern("data-year=\"${today.year - 2}\" data-finished=\"1\"\\s+aria-pressed=\"false\"")
        assertThat(html).contains("&lt;b&gt;읽는 책&lt;/b&gt;").doesNotContain("<b>읽는 책</b>")
    }

    private fun render(
        path: String,
        loggedIn: Boolean,
    ): String {
        val request = get(path)
        if (loggedIn) {
            val principal = mapOf("sub" to "g-owner", "email" to "owner@example.com", "nickname" to "owner")
            request.with(authentication(UsernamePasswordAuthenticationToken(principal, null, emptyList())))
        }
        return mockMvc
            .perform(request)
            .andExpect(status().isOk)
            .andReturn()
            .response.contentAsString
    }

    private fun givenBooks(vararg entries: BookshelfEntry) {
        given(bookshelfRepository.findByUserIdAndStatusOrderByCreatedAtDesc("g-owner", Status.ACTIVE))
            .willReturn(entries.toList())
    }

    private fun entry(
        title: String,
        finishedAt: LocalDate?,
    ) = BookshelfEntry(
        id = title,
        userId = "g-owner",
        bookTitle = title,
        bookAuthor = "저자",
        bookThumbnail = null,
        bookIsbn = title,
        startedAt = null,
        finishedAt = finishedAt,
    )
}
