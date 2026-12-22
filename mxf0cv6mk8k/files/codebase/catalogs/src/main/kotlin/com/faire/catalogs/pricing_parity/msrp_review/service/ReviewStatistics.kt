package com.faire.catalogs.pricing_parity.msrp_review.service
/** Pagination and daily-progress counters surfaced to reviewers when claiming an MSRP review batch. */
internal data class ReviewStatistics(
    val pageInAudit: Long,
    val totalPagesInAudit: Long,
    val reviewsCompletedToday: Long,
)
