package com.woocurlee.bookview.controller

import com.woocurlee.bookview.domain.Review
import com.woocurlee.bookview.domain.Status
import com.woocurlee.bookview.repository.ReviewRepository
import com.woocurlee.bookview.service.SequenceService
import java.util.Optional
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.mockito.ArgumentCaptor
import org.mockito.ArgumentMatchers.any
import org.mockito.BDDMockito.given
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.http.MediaType
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication
import org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity
import org.springframework.test.context.bean.override.mockito.MockitoBean
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.springframework.test.web.servlet.setup.DefaultMockMvcBuilder
import org.springframework.test.web.servlet.setup.MockMvcBuilders
import org.springframework.web.context.WebApplicationContext

/** 리뷰 작성, 수정, 삭제 API의 작성자 확인과 별점 검사. (DB 접근은 모두 목) */
@SpringBootTest
class ReviewWriteApiTest {
    @Autowired lateinit var context: WebApplicationContext

    @MockitoBean lateinit var reviewRepository: ReviewRepository

    @MockitoBean lateinit var sequenceService: SequenceService

    private lateinit var mockMvc: MockMvc

    @BeforeEach
    fun setUp() {
        mockMvc =
            MockMvcBuilders
                .webAppContextSetup(context)
                .apply<DefaultMockMvcBuilder>(springSecurity())
                .build()
        given(reviewRepository.save(any(Review::class.java))).willAnswer { it.getArgument(0) }
    }

    @Test
    fun `다른 사용자는 남의 리뷰를 수정할 수 없다`() {
        givenReview(Status.ACTIVE)

        mockMvc
            .perform(put("/api/reviews/r1").asUser("g-other").json(updateBody(rating = 3)))
            .andExpect(status().isNotFound)

        verify(reviewRepository, never()).save(any(Review::class.java))
    }

    @Test
    fun `다른 사용자는 남의 리뷰를 삭제할 수 없다`() {
        givenReview(Status.ACTIVE)

        mockMvc
            .perform(delete("/api/reviews/r1").asUser("g-other"))
            .andExpect(status().isNotFound)

        verify(reviewRepository, never()).save(any(Review::class.java))
    }

    @Test
    fun `작성자는 자기 리뷰를 수정하고 삭제할 수 있다`() {
        givenReview(Status.ACTIVE)

        mockMvc
            .perform(put("/api/reviews/r1").asUser("g-owner").json(updateBody(rating = 2)))
            .andExpect(status().isOk)
        mockMvc
            .perform(delete("/api/reviews/r1").asUser("g-owner"))
            .andExpect(status().isNoContent)

        val saved = ArgumentCaptor.forClass(Review::class.java)
        verify(reviewRepository, org.mockito.Mockito.times(2)).save(saved.capture())
        assertThat(saved.allValues[0].rating).isEqualTo(2)
        assertThat(saved.allValues[0].userId).isEqualTo("g-owner")
        assertThat(saved.allValues[1].status).isEqualTo(Status.DELETED)
    }

    @Test
    fun `범위 밖 별점으로 수정하면 400이고 저장하지 않는다`() {
        givenReview(Status.ACTIVE)

        listOf(0, 6, -1, Int.MAX_VALUE).forEach { rating ->
            mockMvc
                .perform(put("/api/reviews/r1").asUser("g-owner").json(updateBody(rating)))
                .andExpect(status().isBadRequest)
        }

        verify(reviewRepository, never()).save(any(Review::class.java))
    }

    @Test
    fun `범위 밖 별점으로 작성하면 400이고 저장하지 않는다`() {
        listOf(0, 6, Int.MAX_VALUE).forEachIndexed { index, rating ->
            mockMvc
                .perform(post("/api/reviews").asUser("g-writer-$index").json(createBody(rating)))
                .andExpect(status().isBadRequest)
        }

        verify(reviewRepository, never()).save(any(Review::class.java))
    }

    @Test
    fun `1에서 5 사이 별점으로는 작성할 수 있다`() {
        mockMvc
            .perform(post("/api/reviews").asUser("g-writer-ok").json(createBody(5)))
            .andExpect(status().isOk)

        verify(reviewRepository).save(any(Review::class.java))
    }

    private fun givenReview(status: Status) {
        given(reviewRepository.findById("r1")).willReturn(Optional.of(review(status)))
    }

    private fun review(status: Status) =
        Review(
            id = "r1",
            reviewNo = 7,
            userId = "g-owner",
            title = "리뷰 제목",
            bookTitle = "책",
            bookAuthor = "저자",
            bookIsbn = "isbn",
            bookThumbnail = null,
            rating = 4,
            quote = "명언 문장입니다",
            content = "<p>본문</p>",
            status = status,
        )

    private fun MockHttpServletRequestBuilder.asUser(googleId: String): MockHttpServletRequestBuilder {
        val principal = mapOf("sub" to googleId, "email" to "$googleId@example.com", "nickname" to googleId)
        return with(authentication(UsernamePasswordAuthenticationToken(principal, null, emptyList())))
    }

    private fun MockHttpServletRequestBuilder.json(body: String): MockHttpServletRequestBuilder =
        contentType(MediaType.APPLICATION_JSON).content(body)

    private fun updateBody(rating: Int) =
        """{"title":"바뀐 제목","content":"<p>바뀐 본문</p>","rating":$rating,"quote":"바뀐 명언입니다"}"""

    private fun createBody(rating: Int) =
        """{"title":"제목","bookTitle":"책","bookAuthor":"저자","bookIsbn":"isbn","bookThumbnail":null,""" +
            """"rating":$rating,"quote":"명언 문장입니다","content":"<p>본문</p>"}"""
}
