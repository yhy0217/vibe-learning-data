package com.faire.layout.product_page

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.Logger
import com.faire.core.logging.SlowLogger
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.persistence.RetailerPurchasedProductQueries
import com.faire.persistence.Transactor
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime

private val logger = Logger.getLogger(ProductArea.PRODUCT_PAGE_MINISHOP_AND_RECOMMENDATIONS)

internal sealed interface BuyModeJourney {
    data object NewToBrand : BuyModeJourney
    data class Returning(val anchor: DateTime) : BuyModeJourney
    data class Unknown(val reason: BuyModeJourneyUnknownReason) : BuyModeJourney
}

internal enum class BuyModeJourneyUnknownReason {
    LOOKUP_FAILED,
    MISSING_ANCHOR,
}

@Singleton
internal class BuyModeJourneyResolver @Inject constructor(
    private val transactor: Transactor,
) {
    private val slowLogger = SlowLogger(logger)

    fun resolve(retailerToken: Token<RETAILER>, brandToken: Token<BRAND>): BuyModeJourney {
        val row = try {
            transactor.callReplicaReadOnly { session ->
                RetailerPurchasedProductQueries.findBrandJourneyRowByRetailerAndBrand(
                    session = session,
                    retailerToken = retailerToken,
                    brandToken = brandToken,
                )
            }
        } catch (e: Exception) {
            slowLogger.warn(
                key = "buy-mode-journey-lookup-failed",
                throwable = e,
                messageSupplier = { "Buy Mode brand journey lookup failed" },
                metadataSupplier = {
                    CustomLogDetails.metadata("retailerToken" to retailerToken.id, "brandToken" to brandToken.id)
                },
            )
            return unknown(BuyModeJourneyUnknownReason.LOOKUP_FAILED)
        }
        if (!row.hasOrdered) return BuyModeJourney.NewToBrand

        val anchor = row.anchor ?: return unknown(BuyModeJourneyUnknownReason.MISSING_ANCHOR)
        return BuyModeJourney.Returning(anchor)
    }

    private fun unknown(reason: BuyModeJourneyUnknownReason): BuyModeJourney.Unknown {
        BuyModeJourneyUnknownMetric.increment(BuyModeJourneyUnknownMetric.Labels.REASON withValue reason)
        return BuyModeJourney.Unknown(reason)
    }
}
