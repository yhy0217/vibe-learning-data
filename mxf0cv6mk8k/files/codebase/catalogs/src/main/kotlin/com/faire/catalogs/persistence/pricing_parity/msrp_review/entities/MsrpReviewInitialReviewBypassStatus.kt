package com.faire.catalogs.persistence.pricing_parity.msrp_review.entities

/** Records when initial review was bypassed because the audit passed or failed sampling. */
enum class MsrpReviewInitialReviewBypassStatus {
    AUTO_VERIFIED,
    AUTO_REJECTED,
}
