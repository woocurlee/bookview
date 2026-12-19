package com.woocurlee.bookview.controller

import com.woocurlee.bookview.domain.Review
import com.woocurlee.bookview.dto.CreateReviewRequest
import com.woocurlee.bookview.dto.UpdateReviewRequest
import com.woocurlee.bookview.ratelimit.RateLimited
import com.woocurlee.bookview.ratelimit.WriteAction
import com.woocurlee.bookview.service.CommentService
import com.woocurlee.bookview.service.ReviewService
import org.springframework.data.domain.PageRequest
import org.springframework.data.domain.Sort
import org.springframework.http.ResponseEntity
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController

@RestController
@RequestMapping("/api/reviews")
class ReviewController(
    private val reviewService: ReviewService,
    private val commentService: CommentService,
) {
    @GetMapping
    fun getAllReviews(
        @RequestParam(defaultValue = "0") page: Int,
        @RequestParam(defaultValue = "10") size: Int,
    ): ResponseEntity<Map<String, Any>> {
        val pageable = PageRequest.of(page, size, Sort.by("createdAt").descending())
        val reviewsPage = reviewService.getReviews(pageable)

        return ResponseEntity.ok(
            mapOf(
                "reviews" to reviewsPage.content,
                "hasMore" to reviewsPage.hasNext(),
                "contentPreviews" to reviewService.getContentPreviews(reviewsPage.content),
                "commentCounts" to commentService.getCommentCounts(reviewsPage.content.mapNotNull { it.id }),
            ),
        )
    }

    @PostMapping
    @RateLimited(WriteAction.REVIEW_CREATE)
    fun createReview(
        @RequestBody request: CreateReviewRequest,
        @AuthenticationPrincipal principal: Any,
    ): ResponseEntity<Any> {
        val review =
            Review(
                userId = googleIdOf(principal),
                title = request.title,
                bookTitle = request.bookTitle,
                bookAuthor = request.bookAuthor,
                bookIsbn = request.bookIsbn,
                bookThumbnail = request.bookThumbnail,
                rating = request.rating,
                quote = request.quote,
                content = request.content,
                visibility = request.visibility,
            )
        return try {
            ResponseEntity.ok(reviewService.createReview(review))
        } catch (e: IllegalArgumentException) {
            badRequest(e)
        }
    }

    @PutMapping("/{id}")
    @RateLimited(WriteAction.REVIEW_UPDATE)
    fun updateReview(
        @PathVariable id: String,
        @RequestBody request: UpdateReviewRequest,
        @AuthenticationPrincipal principal: Any,
    ): ResponseEntity<Any> =
        try {
            val updated =
                reviewService.updateReview(
                    id,
                    googleIdOf(principal),
                    request.title,
                    request.content,
                    request.rating,
                    request.quote,
                    request.visibility,
                ) ?: return ResponseEntity.notFound().build()
            ResponseEntity.ok(updated)
        } catch (e: IllegalArgumentException) {
            badRequest(e)
        }

    @DeleteMapping("/{id}")
    fun deleteReview(
        @PathVariable id: String,
        @AuthenticationPrincipal principal: Any,
    ): ResponseEntity<Void> =
        if (reviewService.deleteReview(id, googleIdOf(principal))) {
            ResponseEntity.noContent().build()
        } else {
            ResponseEntity.notFound().build()
        }

    private fun googleIdOf(principal: Any): String = (principal as Map<*, *>)["sub"].toString()

    private fun badRequest(e: IllegalArgumentException): ResponseEntity<Any> =
        ResponseEntity.badRequest().body(mapOf("message" to (e.message ?: "잘못된 요청입니다.")))
}
