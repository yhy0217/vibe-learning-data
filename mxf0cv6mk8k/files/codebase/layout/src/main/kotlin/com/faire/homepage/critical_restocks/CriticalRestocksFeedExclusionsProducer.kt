package com.faire.homepage.critical_restocks

import com.faire.api.RuntimeTimeoutException
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.mapToSet
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.LogMetadataKeys
import com.faire.core.logging.Logger
import com.faire.core.logging.SlowLogger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.homepage.critical_restocks.CriticalRestocksSelection.Arm
import com.faire.homepage.critical_restocks.CriticalRestocksSelection.Selected
import com.faire.homepage.critical_restocks.CriticalRestocksSelection.SuppressReason
import com.faire.homepage.critical_restocks.CriticalRestocksSelection.Suppressed
import com.faire.homepage.critical_restocks.metrics.CriticalRestocksFeedDedupOutcomeMetric
import com.faire.homepage.critical_restocks.metrics.CriticalRestocksFeedDedupOutcomeMetric.Labels.OUTCOME
import com.faire.homepage.critical_restocks.metrics.CriticalRestocksFeedDedupOutcomeMetric.Outcome
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val slowLogger = SlowLogger(Logger.getLogger(ProductArea.LOGGED_IN_HOMEPAGE))

internal data class CriticalRestocksFeedExclusions(val productTokens: Set<Token<PRODUCT>>) {
    companion object {
        val NONE = CriticalRestocksFeedExclusions(setOf())
    }
}

@Singleton
@TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)
internal class CriticalRestocksFeedExclusionsProducer @Inject constructor() : Producer {
    @Produces
    fun produces(
        context: LayoutCompilerContext,
        selection: Result<CriticalRestocksSelection?>,
    ): CriticalRestocksFeedExclusions {
        val selected = selection.getOrElse { return excludeNothing(failureOutcome(it)) }
        if (selected is Suppressed) return excludeNothing(suppressedOutcome(selected.reason))
        if (selected !is Selected) return CriticalRestocksFeedExclusions.NONE
        if (selected.arm != Arm.TREATMENT) return excludeNothing(Outcome.NOT_FILTERED)

        val excluded = selected.products.mapToSet { it.productToken }
        CriticalRestocksFeedDedupOutcomeMetric.increment(OUTCOME withValue Outcome.FILTERED)
        slowLogger.info(
            key = "critical-restocks-feed-dedup-excluded",
            messageSupplier = { "Critical Restocks feed dedup excluded products" },
            metadataSupplier = {
                mapOf(LogMetadataKeys.RETAILER_TOKEN to context.retailerTokenOptional?.id.orEmpty()) +
                    CustomLogDetails.metadata(
                        "excludedProductTokens" to excluded.joinToString { it.id },
                        "excludedCount" to excluded.size,
                    )
            },
        )
        return CriticalRestocksFeedExclusions(excluded)
    }

    private fun excludeNothing(outcome: Outcome): CriticalRestocksFeedExclusions {
        CriticalRestocksFeedDedupOutcomeMetric.increment(OUTCOME withValue outcome)
        return CriticalRestocksFeedExclusions.NONE
    }

    private fun suppressedOutcome(reason: SuppressReason): Outcome = when (reason) {
        SuppressReason.SCORE_UNAVAILABLE, SuppressReason.ERROR -> Outcome.ERROR
        SuppressReason.DISABLED,
        SuppressReason.NO_SCORES,
        SuppressReason.SCORE_STALE,
        SuppressReason.BELOW_GATE,
        SuppressReason.BELOW_MIN_BRANDS,
        SuppressReason.POS_LINKED,
        -> Outcome.NOT_FILTERED
    }

    private fun failureOutcome(failure: Throwable): Outcome =
        if (failure is RuntimeTimeoutException) Outcome.TIMEOUT else Outcome.ERROR
}
