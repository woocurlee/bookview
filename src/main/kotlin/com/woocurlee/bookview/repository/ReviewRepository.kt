package com.woocurlee.bookview.repository

import com.woocurlee.bookview.domain.Review
import com.woocurlee.bookview.domain.ReviewVisibility.PUBLIC_FILTER
import com.woocurlee.bookview.domain.ReviewVisibility.VISIBLE_FILTER
import com.woocurlee.bookview.domain.Status
import com.woocurlee.bookview.dto.ReviewSitemapProjection
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import org.springframework.data.mongodb.repository.MongoRepository
import org.springframework.data.mongodb.repository.Query

interface ReviewRepository : MongoRepository<Review, String> {
    @Query("{ 'userId': ?0, 'status': ?1, $PUBLIC_FILTER }", sort = "{ 'createdAt': -1 }")
    fun findByUserIdAndStatusOrderByCreatedAtDesc(
        userId: String,
        status: Status,
    ): List<Review>

    fun findByUserIdAndStatusInOrderByCreatedAtDesc(
        userId: String,
        statuses: List<Status>,
    ): List<Review>

    @Query("{ 'reviewNo': ?0, 'status': ?1, $VISIBLE_FILTER }")
    fun findByReviewNoAndStatus(
        reviewNo: Long,
        status: Status,
        viewer: String?,
    ): Review?

    @Query("{ '_id': ?0, 'status': ?1, $VISIBLE_FILTER }")
    fun findVisibleById(
        id: String,
        status: Status,
        viewer: String?,
    ): Review?

    @Query("{ 'reviewNo': ?0, 'status': { '\$in': ?1 }, $VISIBLE_FILTER }")
    fun findByReviewNoAndStatusIn(
        reviewNo: Long,
        statuses: List<Status>,
        viewer: String?,
    ): Review?

    @Query("{ 'status': ?0, $PUBLIC_FILTER }")
    fun findByStatus(
        status: Status,
        pageable: Pageable,
    ): Page<Review>

    @Query(value = "{ 'status': ?0, $PUBLIC_FILTER }", count = true)
    fun countByStatus(status: Status): Long

    @Query(value = "{ 'status': ?0, $PUBLIC_FILTER }", fields = "{ 'reviewNo': 1, 'updatedAt': 1, '_id': 0 }")
    fun findSitemapDataByStatus(
        status: Status,
        pageable: Pageable,
    ): Page<ReviewSitemapProjection>
}
