@file:TagProductArea(ProductArea.PRODUCTS_API)

package com.faire.catalogs.post_transaction_work

import com.faire.catalogs.post_transaction_work.PostTransactionWorkMetrics.PollFailure.Reason
import com.faire.core.common.toExceptionType
import com.faire.core.logging.LogMetadataKeys.ExceptionType
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.utils.isDbContentionInCauseChain

/**
 * Maps a failed lease transaction's exception to a bounded [Reason] for
 * [PostTransactionWorkMetrics.PollFailure].
 *
 * Checks run most-specific first. A shutdown interrupt is not a database fault, so it is pulled out before anything
 * else. Lock/serialization contention is the signal we most want on its own -- it points at claim-query contention
 * that lease and bucket tuning can relieve -- so it is matched next by [isDbContentionInCauseChain]. Everything else
 * falls back to the shared [toExceptionType] taxonomy. The exact exception still rides the "Failed to lease work" warn
 * log, so this only needs enough buckets to trend and alert, not to name every failure.
 */
internal object PollFailureClassifier {
    fun classify(throwable: Throwable): Reason = when {
        hasInterrupt(throwable) -> Reason.INTERRUPTED
        throwable.isDbContentionInCauseChain() -> Reason.CONTENTION
        else -> when (throwable.toExceptionType()) {
            ExceptionType.TRANSIENT -> Reason.INFRASTRUCTURE
            ExceptionType.BUG -> Reason.BUG
            ExceptionType.ERROR -> Reason.OTHER
        }
    }

    /** True if an [InterruptedException] sits anywhere in the cause chain; bounded so a cause cycle cannot loop. */
    private fun hasInterrupt(throwable: Throwable): Boolean =
        generateSequence(throwable, Throwable::cause).take(MAX_CAUSE_DEPTH).any { it is InterruptedException }

    private const val MAX_CAUSE_DEPTH = 32
}
