package com.faire.catalogs.pricing_parity.downrank.service

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime

/**
 * Adapts [DynamoPricingDownrankScoreWriter] to [PricingDownrankScoreWriter] while preserving safe
 * partial-failure semantics: converts [DynamoPricingDownrankWriteException] into
 * [PricingDownrankWriteResult] only when `failedProductTokens` is exact for the attempted write
 * (including skipped batches), otherwise rethrows the exception directly so no drops are deleted.
 */
@Singleton
@TagProductArea(ProductArea.PRICING_PARITY)
internal class DynamoPricingDownrankScoreWriterAdapter @Inject constructor(
    private val dynamoWriter: DynamoPricingDownrankScoreWriter,
) : PricingDownrankScoreWriter {
    override fun write(
        activeScoresByProductToken: Map<Token<PRODUCT>, Long>,
        liftedProductTokens: Set<Token<PRODUCT>>,
        now: DateTime,
    ): PricingDownrankWriteResult {
        val attemptedTokens = activeScoresByProductToken.keys + liftedProductTokens
        return try {
            dynamoWriter.write(
                activeScoresByProductToken = activeScoresByProductToken,
                liftedProductTokens = liftedProductTokens,
                now = now,
            )
            PricingDownrankWriteResult()
        } catch (e: DynamoPricingDownrankWriteException) {
            if (!isExactFailureSet(e, attemptedTokens)) {
                throw e
            }
            PricingDownrankWriteResult(
                failedProductTokens = e.failedProductTokens,
                cause = e,
            )
        }
    }

    private fun isExactFailureSet(
        exception: DynamoPricingDownrankWriteException,
        attemptedTokens: Set<Token<PRODUCT>>,
    ): Boolean {
        val failedTokens = exception.failedProductTokens
        if (failedTokens.isEmpty()) {
            return false
        }
        if (exception.attemptedCount != attemptedTokens.size) {
            return false
        }
        if (exception.writtenCount != attemptedTokens.size - failedTokens.size) {
            return false
        }
        return failedTokens.all { it in attemptedTokens }
    }
}
