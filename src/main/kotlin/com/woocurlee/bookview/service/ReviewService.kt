package com.woocurlee.bookview.service

import com.woocurlee.bookview.common.SequenceNames
import com.woocurlee.bookview.domain.BlockAction
import com.woocurlee.bookview.domain.Review
import com.woocurlee.bookview.domain.ReviewVisibility
import com.woocurlee.bookview.domain.Status
import com.woocurlee.bookview.domain.TargetType
import com.woocurlee.bookview.domain.User
import com.woocurlee.bookview.dto.ReviewSitemapProjection
import com.woocurlee.bookview.repository.BlockLogRepository
import com.woocurlee.bookview.repository.ReviewRepository
import com.woocurlee.bookview.util.HtmlSanitizer
import java.time.LocalDateTime
import org.springframework.data.domain.Page
import org.springframework.data.domain.PageRequest
import org.springframework.data.domain.Pageable
import org.springframework.stereotype.Service

data class ReviewDetail(
    val review: Review,
    val author: User?,
    val isBlocked: Boolean,
    val blockReason: String?,
    val isOwner: Boolean,
) {
    /** 차단된 글은 본인만 접근 가능 */
    val isAccessible: Boolean get() = !isBlocked || isOwner
}

data class ReviewStats(
    val avgRating: String,
    val totalLikes: Long,
)

@Service
class ReviewService(
    private val reviewRepository: ReviewRepository,
    private val sequenceService: SequenceService,
    private val blockLogRepository: BlockLogRepository,
    private val userService: UserService,
) {
    fun getReviewsByUserId(userId: String): List<Review> =
        reviewRepository.findByUserIdAndStatusOrderByCreatedAtDesc(userId, Status.ACTIVE)

    /** 본인 마이페이지용: ACTIVE + BLOCK 리뷰 모두 반환 */
    fun getReviewsByUserIdIncludingBlocked(userId: String): List<Review> =
        reviewRepository.findByUserIdAndStatusInOrderByCreatedAtDesc(userId, listOf(Status.ACTIVE, Status.BLOCK))

    /**
     * 리뷰 상세 조회. ACTIVE/BLOCK 모두 반환하며 소유권·차단 정보를 함께 제공한다.
     * DELETED는 null 반환.
     */
    fun getReviewDetail(
        reviewNo: Long,
        currentGoogleId: String?,
    ): ReviewDetail? {
        val review =
            reviewRepository.findByReviewNoAndStatusIn(reviewNo, listOf(Status.ACTIVE, Status.BLOCK), currentGoogleId)
                ?: return null
        val author = userService.findByGoogleId(review.userId)
        val isOwner = currentGoogleId != null && currentGoogleId == review.userId
        val blockReason =
            if (review.status == Status.BLOCK && review.id != null) {
                blockLogRepository
                    .findFirstByTargetTypeAndTargetIdAndActionOrderByCreatedAtDesc(
                        TargetType.REVIEW,
                        review.id,
                        BlockAction.BLOCK,
                    )?.reason
            } else {
                null
            }
        return ReviewDetail(
            review = review,
            author = author,
            isBlocked = review.status == Status.BLOCK,
            blockReason = blockReason,
            isOwner = isOwner,
        )
    }

    /** 리뷰 목록의 평균 별점·총 좋아요 수를 계산한다. 범위 밖으로 저장된 별점은 1~5로 맞춰 계산한다. */
    fun calculateStats(reviews: List<Review>): ReviewStats {
        val avg = if (reviews.isEmpty()) 0.0 else reviews.sumOf { clampRating(it.rating) }.toDouble() / reviews.size
        return ReviewStats(
            avgRating = String.format("%.1f", avg),
            totalLikes = reviews.sumOf { it.likeCount },
        )
    }

    /** @throws IllegalArgumentException 별점이 1~5가 아닐 때 */
    fun createReview(review: Review): Review {
        ReviewVisibility.validate(review.visibility)
        validateRating(review.rating)
        val reviewNo = sequenceService.getNextSequence(SequenceNames.REVIEW_SEQ)

        // XSS 방지: HTML 새니타이즈
        val sanitizedReview =
            review.copy(
                reviewNo = reviewNo,
                title = HtmlSanitizer.toPlainText(review.title),
                content = HtmlSanitizer.sanitize(review.content),
                quote = HtmlSanitizer.toPlainText(review.quote),
            )

        return reviewRepository.save(sanitizedReview)
    }

    fun getReviews(pageable: Pageable): Page<Review> = reviewRepository.findByStatus(Status.ACTIVE, pageable)

    /**
     * 피드 카드 표기용: 리뷰별 본문 미리보기 (reviewId -> 서식과 링크가 없는 일반 글자).
     * HTML이 아닌 글자이므로 화면에 넣을 때 반드시 이스케이프한다.
     */
    fun getContentPreviews(reviews: List<Review>): Map<String, String> =
        reviews
            .mapNotNull { review -> review.id?.let { it to HtmlSanitizer.toPlainText(review.content) } }
            .toMap()

    /**
     * 작성자 본인의 ACTIVE 리뷰만 수정한다. 차단된 글은 수정 화면과 같게 수정할 수 없다.
     * @return 리뷰가 없거나 작성자가 아니면 null
     * @throws IllegalArgumentException 별점이 1~5가 아닐 때
     */
    fun updateReview(
        id: String,
        userId: String,
        title: String,
        content: String,
        rating: Int,
        quote: String,
        visibility: String? = null,
    ): Review? {
        val review = findOwnedReview(id, userId, listOf(Status.ACTIVE)) ?: return null
        visibility?.let(ReviewVisibility::validate)
        validateRating(rating)

        // XSS 방지: HTML 새니타이즈
        val updated =
            review.copy(
                title = HtmlSanitizer.toPlainText(title),
                content = HtmlSanitizer.sanitize(content),
                rating = rating,
                visibility = visibility ?: review.visibility,
                quote = HtmlSanitizer.toPlainText(quote),
                updatedAt = LocalDateTime.now(),
            )
        return reviewRepository.save(updated)
    }

    /**
     * 작성자 본인의 리뷰를 소프트 삭제한다. 차단된 글도 작성자는 삭제할 수 있다.
     * @return 리뷰가 없거나 이미 삭제됐거나 작성자가 아니면 false
     */
    fun deleteReview(
        id: String,
        userId: String,
    ): Boolean {
        val review = findOwnedReview(id, userId, listOf(Status.ACTIVE, Status.BLOCK)) ?: return false
        reviewRepository.save(review.copy(status = Status.DELETED, updatedAt = LocalDateTime.now()))
        return true
    }

    private fun findOwnedReview(
        id: String,
        userId: String,
        statuses: List<Status>,
    ): Review? {
        val review = reviewRepository.findById(id).orElse(null) ?: return null
        if (review.status !in statuses || review.userId != userId) return null
        return review
    }

    private fun validateRating(rating: Int) {
        if (rating !in MIN_RATING..MAX_RATING) {
            throw IllegalArgumentException("별점은 ${MIN_RATING}~${MAX_RATING} 사이로 선택해주세요.")
        }
    }

    fun getReviewByReviewNo(
        reviewNo: Long,
        viewer: String?,
    ): Review? = reviewRepository.findByReviewNoAndStatus(reviewNo, Status.ACTIVE, viewer)

    fun getReviewByIdInternal(
        id: String,
        viewer: String?,
    ): Review? = reviewRepository.findVisibleById(id, Status.ACTIVE, viewer)

    fun getActiveReviewsForSitemap(
        page: Int,
        size: Int,
    ): Page<ReviewSitemapProjection> =
        reviewRepository.findSitemapDataByStatus(
            Status.ACTIVE,
            PageRequest.of(page, size),
        )

    fun countActiveReviews(): Long = reviewRepository.countByStatus(Status.ACTIVE)

    companion object {
        const val MIN_RATING = 1
        const val MAX_RATING = 5

        /** 이미 범위 밖으로 저장된 별점을 화면과 통계에 쓸 수 있게 1~5로 맞춘다. */
        fun clampRating(rating: Int): Int = rating.coerceIn(MIN_RATING, MAX_RATING)
    }
}
