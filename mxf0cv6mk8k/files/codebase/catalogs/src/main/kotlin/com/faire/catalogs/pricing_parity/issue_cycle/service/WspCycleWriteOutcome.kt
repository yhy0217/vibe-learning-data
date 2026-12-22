package com.faire.catalogs.pricing_parity.issue_cycle.service

internal enum class WspCycleWriteOutcome {
    APPLIED,
    ALREADY_APPLIED,
    NO_OPEN_CYCLE,
    AUDIT_MISMATCH,
}
