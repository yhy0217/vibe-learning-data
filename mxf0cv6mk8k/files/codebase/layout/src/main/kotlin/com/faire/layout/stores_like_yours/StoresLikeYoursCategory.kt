package com.faire.layout.stores_like_yours

internal data class StoresLikeYoursCategory(
    val pathIdentifier: String,
    val name: String,
    val shareOfSpendPercent: Int,
    val firstImageUrl: String,
    val secondImageUrl: String,
    val ctaLink: String,
)
