package com.woocurlee.bookview.controller

import com.woocurlee.bookview.domain.Review
import com.woocurlee.bookview.domain.Status
import com.woocurlee.bookview.domain.User
import com.woocurlee.bookview.repository.BookshelfRepository
import com.woocurlee.bookview.repository.CommentRepository
import com.woocurlee.bookview.repository.ReviewLikeRepository
import com.woocurlee.bookview.repository.ReviewRepository
import com.woocurlee.bookview.repository.UserRepository
import java.time.LocalDateTime
import org.assertj.core.api.Assertions.assertThat
import org.jsoup.Jsoup
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.params.provider.ValueSource
import org.mockito.BDDMockito.given
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.data.domain.PageImpl
import org.springframework.data.domain.PageRequest
import org.springframework.data.domain.Sort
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

/** 이미 저장된 범위 밖 별점이 있어도 피드, 프로필, 상세 화면은 별 5개 안에서 그린다. (DB 접근은 모두 목) */
@SpringBootTest
class ReviewRatingRenderingTest {
    @Autowired lateinit var context: WebApplicationContext

    @MockitoBean lateinit var reviewRepository: ReviewRepository

    @MockitoBean lateinit var commentRepository: CommentRepository

    @MockitoBean lateinit var userRepository: UserRepository

    @MockitoBean lateinit var bookshelfRepository: BookshelfRepository

    @MockitoBean lateinit var reviewLikeRepository: ReviewLikeRepository

    private lateinit var mockMvc: MockMvc

    @BeforeEach
    fun setUp() {
        mockMvc =
            MockMvcBuilders
                .webAppContextSetup(context)
                .apply<DefaultMockMvcBuilder>(springSecurity())
                .build()
        given(userRepository.findByNicknameAndStatus("writer", Status.ACTIVE)).willReturn(writer)
        given(userRepository.findByGoogleIdAndStatus("g-owner", Status.ACTIVE)).willReturn(writer)
    }

    @ParameterizedTest
    @ValueSource(ints = [7, 0, -3, 100_000])
    fun `피드 카드는 범위 밖 별점도 별 5개로 그린다`(rating: Int) {
        val pageable = PageRequest.of(0, 10, Sort.by("createdAt").descending())
        given(reviewRepository.findByStatus(Status.ACTIVE, pageable))
            .willReturn(PageImpl(listOf(review(rating)), pageable, 1))

        val stars = starsIn(render("/reviews"), "a[href=/r/7] .feed-rating")

        assertThat(stars).hasSize(5)
    }

    @ParameterizedTest
    @ValueSource(ints = [7, 0, -3, 100_000])
    fun `프로필의 리뷰 카드는 범위 밖 별점도 별 5개로 그린다`(rating: Int) {
        given(reviewRepository.findByUserIdAndStatusOrderByCreatedAtDesc("g-owner", Status.ACTIVE))
            .willReturn(listOf(review(rating)))

        val stars = starsIn(render("/u/writer"), ".text-yellow-400")

        assertThat(stars).hasSize(5)
    }

    @ParameterizedTest
    @ValueSource(ints = [7, 0, -3, 100_000])
    fun `리뷰 상세는 범위 밖 별점도 별 5개로 그린다`(rating: Int) {
        given(reviewRepository.findByReviewNoAndStatusIn(7, listOf(Status.ACTIVE, Status.BLOCK), null))
            .willReturn(review(rating))

        val stars = starsIn(render("/r/7"), ".detail-rating")

        assertThat(stars).hasSize(5)
    }

    @Test
    fun `상세 뒤로 가기는 이전 기록이 없을 때 피드로 연결된다`() {
        given(reviewRepository.findByReviewNoAndStatusIn(7, listOf(Status.ACTIVE, Status.BLOCK), null))
            .willReturn(review(5))

        val back = Jsoup.parse(render("/r/7")).select("a#reviewBack[aria-label=뒤로 가기]")

        assertThat(back.single().attr("href")).isEqualTo("/reviews")
    }

    @Test
    fun `작성 화면의 나만 보기는 해제된 상태로 시작한다`() {
        assertThat(isPrivateChecked("/write-review")).isFalse()
    }

    @ParameterizedTest
    @CsvSource("PUBLIC, false", "PRIVATE, true", "OTHER, true")
    fun `수정 화면의 나만 보기는 공개 글이 아니면 체크된 상태로 시작한다`(
        visibility: String,
        checked: Boolean,
    ) {
        given(reviewRepository.findByReviewNoAndStatus(7, Status.ACTIVE, "g-owner"))
            .willReturn(review(5).copy(visibility = visibility))

        assertThat(isPrivateChecked("/r/7/edit")).isEqualTo(checked)
    }

    private fun isPrivateChecked(path: String): Boolean {
        val principal = mapOf("sub" to "g-owner", "email" to "writer@example.com", "nickname" to "writer")
        val login = authentication(UsernamePasswordAuthenticationToken(principal, null, emptyList()))
        val html =
            mockMvc
                .perform(get(path).with(login))
                .andExpect(status().isOk)
                .andReturn()
                .response.contentAsString
        return Jsoup
            .parse(html)
            .select("label input#privateReview[type=checkbox]")
            .single()
            .hasAttr("checked")
    }

    /** 별 영역 안의 ★, ☆ 글자를 센다. */
    private fun starsIn(
        html: String,
        selector: String,
    ): List<Char> =
        Jsoup
            .parse(html)
            .select(selector)
            .text()
            .filter { it == '★' || it == '☆' }
            .toList()

    private fun render(path: String): String =
        mockMvc
            .perform(get(path))
            .andExpect(status().isOk)
            .andReturn()
            .response.contentAsString

    private val writer =
        User(
            googleId = "g-owner",
            email = "writer@example.com",
            nickname = "writer",
            isNicknameSet = true,
        )

    private fun review(rating: Int) =
        Review(
            id = "r1",
            reviewNo = 7,
            userId = "g-owner",
            title = "리뷰 제목",
            bookTitle = "책",
            bookAuthor = "저자",
            bookIsbn = "isbn",
            bookThumbnail = null,
            rating = rating,
            quote = "명언 문장",
            content = "<p>본문</p>",
            createdAt = LocalDateTime.of(2026, 1, 2, 3, 4),
        )
}
