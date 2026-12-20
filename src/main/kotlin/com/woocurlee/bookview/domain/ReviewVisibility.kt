package com.woocurlee.bookview.domain

object ReviewVisibility {
    const val PUBLIC = "PUBLIC"
    const val PRIVATE = "PRIVATE"

    // 누락된 기존 값만 공개로 복원하고, 명시적인 null이나 잘못된 값은 비공개로 읽는다.
    const val READ_VALUE =
        "#{!#root.containsKey('visibility') || '$PUBLIC'.equals(#root['visibility']) ? '$PUBLIC' : '$PRIVATE'}"
    const val PUBLIC_FILTER =
        "'\$or': [{'visibility': {'\$exists': false}}, {'\$expr': {'\$eq': ['\$visibility', '$PUBLIC']}}]"
    const val VISIBLE_FILTER = "'\$or': [{$PUBLIC_FILTER}, {'userId': {'\$eq': ?2, '\$ne': null}}]"

    fun validate(value: String) {
        require(value == PUBLIC || value == PRIVATE) { "공개 범위를 선택해주세요." }
    }
}
