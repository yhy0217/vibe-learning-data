package com.faire.catalogs.pricing_parity.msrp_review.service

import com.faire.catalogs.persistence.pricing_parity.msrp_review.queries.MsrpReviewItemQueries
import com.faire.catalogs.settings.MsrpReviewSettings.MSRP_AUDIT_REVIEW_BYPASS_CONFIG
import com.faire.common.Randoms
import com.faire.common.Token
import com.faire.common.TokenType.MSRP_REVIEW_AUDIT
import com.faire.common.TokenType.MSRP_REVIEW_ITEM
import com.faire.persistence.ReadSession
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Decides which of an audit's items are presented for manual review.
 *
 * QA sampling: a fixed number of items from the initial-review-required subset, sized by
 * [MSRP_AUDIT_REVIEW_BYPASS_CONFIG]'s `qaReviewFixedPolicy.manualReviewSampleSize`, are selected
 * via a partial Fisher-Yates shuffle.
 *
 * Initial-review sampling (at enqueue time): a fixed number of items determined by
 * [MSRP_AUDIT_REVIEW_BYPASS_CONFIG]'s `initialReviewFixedPolicy.manualReviewSampleSize` are
 * selected via a partial Fisher-Yates shuffle so tests can drive the selection deterministically
 * through the injected [Randoms].
 */
@Singleton
internal class MsrpAuditReviewSampler @Inject internal constructor(
    private val settings: Settings,
    private val randoms: Randoms,
) {
    fun sampleQaReviews(
        session: ReadSession,
        auditToken: Token<MSRP_REVIEW_AUDIT>,
    ): List<Token<MSRP_REVIEW_ITEM>> {
        val config = settings.get(MSRP_AUDIT_REVIEW_BYPASS_CONFIG)
        val sampleSize = config.qaReviewFixedPolicy?.manualReviewSampleSize
        require(sampleSize != null && sampleSize > 0) {
            "Configured audit bypass QA review sample size must be non zero, found $sampleSize"
        }

        val itemTokens = MsrpReviewItemQueries.findItemTokensByAudit(
            session,
            auditToken,
            selectRequiredReviewsOnly = true,
        )
        return sampleRandomSubset(itemTokens, sampleSize)
    }

    fun sampleInitialReviews(
        session: ReadSession,
        auditToken: Token<MSRP_REVIEW_AUDIT>,
    ): List<Token<MSRP_REVIEW_ITEM>> {
        val config = settings.get(MSRP_AUDIT_REVIEW_BYPASS_CONFIG)
        val sampleSize = config.initialReviewFixedPolicy?.manualReviewSampleSize
        checkNotNull(sampleSize) { "initialReviewFixedPolicy is null for audit $auditToken" }
        require(sampleSize > 0) { "manualReviewSampleSize must be > 0, was $sampleSize for audit $auditToken" }

        val itemTokens = MsrpReviewItemQueries.findItemTokensByAudit(session, auditToken)
        return sampleRandomSubset(itemTokens, sampleSize)
    }

    /**
     * An alternative to collection.shuffled. It uses core/core-random which allows for
     * determinstic shuffling inside tests.
     */
    private fun <T> sampleRandomSubset(pool: List<T>, sampleSize: Int): List<T> {
        if (pool.size <= sampleSize) return pool

        val mutablePool = pool.toMutableList()
        // Randomize ordering within the pool using a partial Fisher-Yates shuffle
        for (i in 0 until sampleSize) {
            val j = i + randoms.nextInt(mutablePool.size - i)
            val tmp = mutablePool[i]
            mutablePool[i] = mutablePool[j]
            mutablePool[j] = tmp
        }
        return mutablePool.subList(0, sampleSize)
    }
}
