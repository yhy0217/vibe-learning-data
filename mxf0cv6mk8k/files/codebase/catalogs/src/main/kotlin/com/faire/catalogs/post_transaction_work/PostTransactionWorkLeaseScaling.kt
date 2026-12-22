@file:TagProductArea(ProductArea.PRODUCTS_API)

package com.faire.catalogs.post_transaction_work

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea

/**
 * Pure policy for runtime `claim_leases` changes.
 *
 * Enforces the durable-work invariant that the lease pool never exceeds the bucket space
 * (`claimBuckets >= claimLeases`) and that a queue always keeps at least one lease. Requested values
 * that violate a guardrail are rejected explicitly so the worker runtime keeps its current, valid
 * size instead of silently applying an out-of-range change.
 */
internal object PostTransactionWorkLeaseScaling {
    /** Outcome of evaluating a requested lease count against the currently applied count. */
    sealed interface Decision {
        /** The requested count already matches the applied count; no resize needed. */
        data object NoChange : Decision

        /** The requested count is valid and differs from the applied count. */
        data class Resize(val target: Int) : Decision

        /** The requested count violates a guardrail and must be ignored. */
        data class Reject(val reason: String) : Decision
    }

    /**
     * Resolves what to do when a [desired] lease count is observed against the [current] applied count.
     *
     * @param current lease count the pool is currently sized to.
     * @param desired lease count requested at runtime (e.g. from a setting).
     * @param claimBuckets stable bucket space; the lease count must not exceed it.
     */
    fun resolve(current: Int, desired: Int, claimBuckets: Int): Decision {
        if (desired == current) {
            return Decision.NoChange
        }
        if (!isValid(desired, claimBuckets)) {
            return Decision.Reject("claimLeases ($desired) must be in 1..claimBuckets ($claimBuckets)")
        }
        return Decision.Resize(desired)
    }

    /** True if [claimLeases] is a usable pool size for [claimBuckets] (`1..claimBuckets`). */
    fun isValid(claimLeases: Int, claimBuckets: Int): Boolean = claimLeases in 1..claimBuckets

    /**
     * Clamps [claimLeases] into the usable pool range (`1..claimBuckets`). Used at startup so an
     * out-of-range setting keeps the service bootable instead of failing every pod on the next
     * deploy; the runtime path rejects-and-keeps instead, since it already has a valid applied size.
     */
    fun clampToValid(claimLeases: Int, claimBuckets: Int): Int = claimLeases.coerceIn(1, claimBuckets)
}
