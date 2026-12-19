package com.woocurlee.bookview.controller

import com.woocurlee.bookview.domain.Review
import com.woocurlee.bookview.domain.Status
import com.woocurlee.bookview.repository.CommentRepository
import com.woocurlee.bookview.repository.ReviewRepository
import java.time.LocalDateTime
import org.assertj.core.api.Assertions.assertThat
import org.jsoup.Jsoup
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.mockito.BDDMockito.given
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.data.domain.PageImpl
import org.springframework.data.domain.PageRequest
import org.springframework.data.domain.Sort
import org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity
import org.springframework.test.context.bean.override.mockito.MockitoBean
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.springframework.test.web.servlet.setup.DefaultMockMvcBuilder
import org.springframework.test.web.servlet.setup.MockMvcBuilders
import org.springframework.web.context.WebApplicationContext

/** 피드 카드(서버 렌더, 무한 스크롤 API)의 본문 미리보기를 확인한다. (DB 접근은 모두 목) */
@SpringBootTest
class ReviewFeedRenderingTest {
    @Autowired lateinit var context: WebApplicationContext

    @MockitoBean lateinit var reviewRepository: ReviewRepository

    @MockitoBean lateinit var commentRepository: CommentRepository

    private lateinit var mockMvc: MockMvc

    @BeforeEach
    fun setUp() {
        mockMvc =
            MockMvcBuilders
                .webAppContextSetup(context)
                .apply<DefaultMockMvcBuilder>(springSecurity())
                .build()
    }

    @Test
    fun `본문에 링크가 있어도 카드 안에 링크가 중첩되지 않고 날짜와 좋아요까지 카드 링크에 들어간다`() {
        givenContent("""<p>앞 <a href="https://example.com/x">링크</a> 뒤</p>""")

        val html = renderFeed()

        // 파서는 중첩 <a>를 스스로 끊어 버리므로 원본 문자열에서 여닫는 순서를 직접 확인한다
        var depth = 0
        Regex("<a[\\s>]|</a>").findAll(html).forEach {
            depth += if (it.value == "</a>") -1 else 1
            assertThat(depth).isBetween(0, 1)
        }
        assertThat(html).doesNotContain("https://example.com/x")
        val card = Jsoup.parse(html).select("a[href=/r/7]").single()
        assertThat(card.text()).contains("앞 링크 뒤", "2026-01-02 03:04", "42")
    }

    @Test
    fun `본문에 글자로 적힌 HTML은 한 번만 이스케이프되어 글자로 보인다`() {
        givenContent("<p>&lt;img src=x onerror=alert(1)&gt; A &amp; B</p>")

        val html = renderFeed()

        assertThat(html).contains("&lt;img src=x onerror=alert(1)&gt; A &amp; B")
        assertThat(html).doesNotContain("<img src=x", "&amp;lt;")
    }

    @Test
    fun `문단, 제목, 목록, 줄바꿈 경계의 글자는 붙지 않고 문장 속 서식은 띄어지지 않는다`() {
        givenContent(
            "<h2>제목</h2><p>하나<br>둘 <strong>굵</strong>게</p>" +
                "<ul><li><p>항목1</p></li><li>항목2</li></ul><p>끝</p>",
        )

        val preview =
            Jsoup
                .parse(renderFeed())
                .select("a[href=/r/7] .line-clamp-3")
                .single()
                .text()

        assertThat(preview).isEqualTo("제목 하나 둘 굵게 항목1 항목2 끝")
    }

    @Test
    fun `무한 스크롤 API는 서버 렌더 카드와 같은 미리보기를 주고 저장된 본문은 그대로 둔다`() {
        val content = """<p>앞 <a href="https://example.com/x">링크</a></p><p>&lt;b&gt; 뒤</p>"""
        givenContent(content)
        val serverPreview =
            Jsoup
                .parse(renderFeed())
                .select("a[href=/r/7] .line-clamp-3")
                .single()
                .text()

        mockMvc
            .perform(get("/api/reviews"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.contentPreviews.r1").value("앞 링크 <b> 뒤"))
            .andExpect(jsonPath("$.contentPreviews.r1").value(serverPreview))
            .andExpect(jsonPath("$.reviews[0].content").value(content))
    }

    @Test
    fun `서버 렌더 카드는 하나의 목록 안에 있어 더 불러온 카드가 마지막 카드 뒤에 붙는다`() {
        val pageable = PageRequest.of(0, 10, Sort.by("createdAt").descending())
        val reviews = listOf(review("r1", 7), review("r2", 8), review("r3", 9))
        given(reviewRepository.findByStatus(Status.ACTIVE, pageable)).willReturn(PageImpl(reviews, pageable, 3))

        val doc = Jsoup.parse(renderFeed())

        assertThat(doc.select("#reviewsContainer")).hasSize(1)
        assertThat(doc.select("#reviewsContainer > a").map { it.attr("href") }).containsExactly("/r/7", "/r/8", "/r/9")
    }

    private fun renderFeed(): String =
        mockMvc
            .perform(get("/reviews"))
            .andExpect(status().isOk)
            .andReturn()
            .response.contentAsString

    private fun givenContent(content: String) {
        val review = review("r1", 7).copy(content = content)
        val pageable = PageRequest.of(0, 10, Sort.by("createdAt").descending())
        given(reviewRepository.findByStatus(Status.ACTIVE, pageable)).willReturn(PageImpl(listOf(review), pageable, 1))
        given(commentRepository.countByReviewIds(listOf("r1"), Status.ACTIVE)).willReturn(emptyList())
    }

    private fun review(
        id: String,
        reviewNo: Long,
    ) = Review(
        id = id,
        reviewNo = reviewNo,
        userId = "g-owner",
        title = "리뷰 제목",
        bookTitle = "책",
        bookAuthor = "저자",
        bookIsbn = "isbn",
        bookThumbnail = null,
        rating = 4,
        quote = "명언 문장",
        content = "<p>본문</p>",
        likeCount = 42,
        createdAt = LocalDateTime.of(2026, 1, 2, 3, 4),
    )
}
