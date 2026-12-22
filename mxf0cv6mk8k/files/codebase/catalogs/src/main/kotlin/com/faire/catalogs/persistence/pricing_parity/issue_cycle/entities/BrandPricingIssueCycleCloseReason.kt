package com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities

enum class BrandPricingIssueCycleCloseReason {
    ALL_REMEDIATED_BEFORE_DEADLINE,
    PARTIAL_DOWNRANK,
    NO_ACTION,
    APPEAL_APPROVED,
    APPEAL_DENIED,
    POST_DEADLINE_REMEDIATE,
    INVALIDATED,
    NO_VIOLATIONS,
    PARTIAL_REMEDIATION,
}
