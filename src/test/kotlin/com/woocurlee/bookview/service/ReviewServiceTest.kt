package com.woocurlee.bookview.service

import com.woocurlee.bookview.domain.Review
import com.woocurlee.bookview.domain.Status
import com.woocurlee.bookview.repository.BlockLogRepository
import com.woocurlee.bookview.repository.ReviewRepository
import java.util.Optional
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.mockito.ArgumentCaptor
import org.mockito.ArgumentMatchers.any
import org.mockito.BDDMockito.given
import org.mockito.Mock
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.mockito.Mockito.verifyNoInteractions
import org.mockito.junit.jupiter.MockitoExtension

@ExtendWith(MockitoExtension::class)
class ReviewServiceTest {
    @Mock lateinit var reviewRepository: ReviewRepository

    @Mock lateinit var sequenceService: SequenceService

    @Mock lateinit var blockLogRepository: BlockLogRepository

    @Mock lateinit var userService: UserService

    private lateinit var reviewService: ReviewService

    @BeforeEach
    fun setUp() {
        reviewService = ReviewService(reviewRepository, sequenceService, blockLogRepository, userService)
    }

    @Test
    fun `차단된 글은 작성자도 수정할 수 없다`() {
        given(reviewRepository.findById("r1")).willReturn(Optional.of(review(Status.BLOCK)))

        assertThat(reviewService.updateReview("r1", "g-owner", "제목", "<p>본문</p>", 3, "명언")).isNull()
        verify(reviewRepository, never()).save(any(Review::class.java))
    }

    @Test
    fun `차단된 글은 작성자가 삭제할 수 있고 다른 사용자는 삭제할 수 없다`() {
        given(reviewRepository.findById("r1")).willReturn(Optional.of(review(Status.BLOCK)))
        given(reviewRepository.save(any(Review::class.java))).willAnswer { it.getArgument(0) }

        assertThat(reviewService.deleteReview("r1", "g-other")).isFalse()
        assertThat(reviewService.deleteReview("r1", "g-owner")).isTrue()

        val saved = ArgumentCaptor.forClass(Review::class.java)
        verify(reviewRepository).save(saved.capture())
        assertThat(saved.value.status).isEqualTo(Status.DELETED)
    }

    @Test
    fun `이미 삭제된 글과 없는 글은 수정, 삭제하지 않는다`() {
        given(reviewRepository.findById("r1")).willReturn(Optional.of(review(Status.DELETED)))
        given(reviewRepository.findById("none")).willReturn(Optional.empty())

        assertThat(reviewService.deleteReview("r1", "g-owner")).isFalse()
        assertThat(reviewService.updateReview("r1", "g-owner", "제목", "본문", 3, "명언")).isNull()
        assertThat(reviewService.deleteReview("none", "g-owner")).isFalse()
        verify(reviewRepository, never()).save(any(Review::class.java))
    }

    @Test
    fun `남의 글을 고칠 때는 별점이 틀려도 400이 아니라 없음으로 답한다`() {
        given(reviewRepository.findById("r1")).willReturn(Optional.of(review(Status.ACTIVE)))

        assertThat(reviewService.updateReview("r1", "g-other", "제목", "본문", 99, "명언")).isNull()
    }

    @Test
    fun `작성할 때 범위 밖 별점은 번호를 받기 전에 거절한다`() {
        assertThatThrownBy { reviewService.createReview(review(Status.ACTIVE).copy(id = null, rating = 6)) }
            .isInstanceOf(IllegalArgumentException::class.java)
        verifyNoInteractions(sequenceService)
    }

    @Test
    fun `평균 별점은 범위 밖으로 저장된 값을 1에서 5로 맞춰 계산한다`() {
        val reviews =
            listOf(
                review(Status.ACTIVE).copy(rating = Int.MAX_VALUE),
                review(Status.ACTIVE).copy(rating = Int.MAX_VALUE),
                review(Status.ACTIVE).copy(rating = -10),
                review(Status.ACTIVE).copy(rating = 3),
            )

        assertThat(reviewService.calculateStats(reviews).avgRating).isEqualTo("3.5")
    }

    @Test
    fun `수정 요청에서 공개 범위를 생략하면 나만 보기를 유지한다`() {
        given(
            reviewRepository.findById("r1"),
        ).willReturn(Optional.of(review(Status.ACTIVE).copy(visibility = "PRIVATE")))
        given(reviewRepository.save(any(Review::class.java))).willAnswer { it.getArgument(0) }
        val updated = reviewService.updateReview("r1", "g-owner", "제목", "본문", 3, "명언")
        assertThat(updated?.visibility).isEqualTo("PRIVATE")
    }

    @Test
    fun `알 수 없는 공개 범위는 저장하지 않는다`() {
        assertThatThrownBy { reviewService.createReview(review(Status.ACTIVE).copy(visibility = "OTHER")) }
            .isInstanceOf(IllegalArgumentException::class.java)
        verifyNoInteractions(sequenceService, reviewRepository)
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
}
