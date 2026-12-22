package com.faire.carts

import com.faire.carts.filter_sections.FilterArguments
import com.faire.carts.persistence.BrandCartDetailsQueries
import com.faire.carts.persistence.DbBrandCartDetails
import com.faire.carts.persistence.RetailerQueries
import com.faire.carts.producers.BrandCartDetailsDarkReadComparisonMetric.SourceValues
import com.faire.carts.producers.BrandCartDetailsDiscrepancyCheckConfig
import com.faire.carts.producers.BrandCartDetailsGraph
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.CART)

@Singleton
internal class BrandCartDetailsComputer @Inject constructor(
    private val transactor: Transactor,
    private val dbBrandCartDetailsFactory: DbBrandCartDetails.Factory,
    private val brandCartDetailsGraph: BrandCartDetailsGraph,
    private val validatedGetCartRequestValidator: ValidatedGetCartRequest.Validator,
) {
    fun updateBrandCartDetails(
        retailerToken: Token<RETAILER>,
        brandTokens: Set<Token<BRAND>>,
        recordDiscrepancies: Boolean = false,
    ) {
        if (brandTokens.isEmpty()) {
            return
        }

        // TODO: Figure out why CartRetailerLoader doesn't have localeKey in tests
        val cartRetailer = transactor.callReplicaReadOnly { session ->
            RetailerQueries.findByToken(session, retailerToken).toCartRetailer()
        }

        if (cartRetailer.cartToken == null || cartRetailer.localeKey == null || cartRetailer.currencyUnit == null) {
            logger.error(
                message = "Cannot compute brand cart details for retailer.",
                metadata = mapOf(
                    "retailerToken" to retailerToken,
                    "cartToken" to (cartRetailer.cartToken ?: "null"),
                    "localeKey" to (cartRetailer.localeKey ?: "null"),
                    "currencyUnit" to (cartRetailer.currencyUnit ?: "null"),
                ),
            )
            return
        }

        val discrepancyCheckMode = if (recordDiscrepancies) {
            BrandCartDetailsDiscrepancyCheckConfig.Enabled(source = SourceValues.REFRESH, logDiscrepancies = false)
        } else {
            BrandCartDetailsDiscrepancyCheckConfig.Disabled
        }

        val computedDetailsByBrandCartToken = brandCartDetailsGraph.produce(
            cartRetailer = cartRetailer,
            validatedGetCartRequest = validatedGetCartRequestValidator.validateBrandCartsRequest(
                cartRetailer.cartToken,
                brandTokens,
                retailerToken,
            ),
            filterArguments = FilterArguments(),
            localeKey = cartRetailer.localeKey,
            discrepancyCheckMode = discrepancyCheckMode,
        ).computedDetailsByBrandCartToken
        transactor.callPrimary { session ->
            val brandCartTokens = computedDetailsByBrandCartToken.keys
            val existingDetails = BrandCartDetailsQueries.listByTokens(session, brandCartTokens)

            val existingDetailsByToken = existingDetails.associateBy { it.brandCartToken }

            val (detailsToUpdate, detailsToCreate) = computedDetailsByBrandCartToken.values
                .partition { existingDetailsByToken.containsKey(it.brandCartToken) }

            for (computedDetails in detailsToCreate) {
                dbBrandCartDetailsFactory.create(session, computedDetails)
            }

            for (computedDetails in detailsToUpdate) {
                val existingDetail = existingDetailsByToken.getValue(computedDetails.brandCartToken)
                existingDetail.update(computedDetails)
            }
        }
    }
}
