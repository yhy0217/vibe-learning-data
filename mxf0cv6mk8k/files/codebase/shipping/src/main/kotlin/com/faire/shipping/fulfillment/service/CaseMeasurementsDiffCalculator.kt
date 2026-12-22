package com.faire.shipping.fulfillment.service

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.mapNotNullValues
import com.faire.common.mapToSet
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.Logger
import com.faire.core.logging.SlowLogger
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.measurements.Measurements
import com.faire.shipping.fulfillment.jobs.FulfillmentUpdateProductCaseMeasurementsJob
import com.faire.shipping.fulfillment.jobs.ProductOptionCaseMeasurements
import com.faire.shipping.fulfillment.persistence.queries.ProductVendorMatch

private val slowLogger = SlowLogger(Logger.getLogger(ProductArea.FULFILLED_BY_FAIRE))

internal object CaseMeasurementsDiffCalculator {
    private data class MatchedVendorMeasurement(
        val optionToken: Token<PRODUCT_OPTION>,
        val productToken: Token<PRODUCT>,
        val vendorCaseMeasurements: Measurements,
    )

    data class ChangedOption(
        val optionToken: Token<PRODUCT_OPTION>,
        val productToken: Token<PRODUCT>,
        val vendorCaseMeasurements: Measurements,
    )

    enum class SkipReason { FILTERED, UNCHANGED, UNMATCHED, CONFLICTING }

    data class DiffResult(
        val jobs: List<FulfillmentUpdateProductCaseMeasurementsJob>,
        val skipCountByReason: Map<SkipReason, Int>,
        val vendorCaseMeasurementsByOptionToken: Map<Token<PRODUCT_OPTION>, Set<Measurements>>,
    )

    fun calculate(
        brandToken: Token<BRAND>,
        vendorProductMeasurements: List<VendorProductMeasurement>,
        vendorMatches: List<ProductVendorMatch>,
        catalogCaseMeasurementsByOptionToken: Map<Token<PRODUCT_OPTION>, Measurements?>,
        bundleVendorInventoryIds: Set<String>,
        earlierVendorCaseMeasurementsByOptionToken: Map<Token<PRODUCT_OPTION>, Set<Measurements>> = mapOf(),
    ): DiffResult {
        val skipReasons = mutableListOf<SkipReason>()
        val prepackVendorInventoryIds = vendorMatches.asSequence()
            .filter { it.prepackRecipe != null }
            .mapToSet { it.vendorInventoryId }
        val vendorMatchByVendorInventoryId = uniqueOptionMatchByVendorInventoryId(
            vendorMatches = vendorMatches,
            brandOptionTokens = catalogCaseMeasurementsByOptionToken.keys,
        )
        val matchedVendorMeasurements = vendorProductMeasurements.mapNotNull { vendorProductMeasurement ->
            val isPrepackMeasurement = vendorProductMeasurement.vendorInventoryId in prepackVendorInventoryIds ||
                PrepackSkuResolver.isPackSku(vendorProductMeasurement.sku)
            if (isPrepackMeasurement) {
                skipReasons.add(SkipReason.FILTERED)
                return@mapNotNull null
            }
            val vendorMatch = vendorMatchByVendorInventoryId[vendorProductMeasurement.vendorInventoryId]
            val optionToken = vendorMatch?.productOptionToken
            if (optionToken == null) {
                slowLogger.warn(
                    key = "case-measurements-unmatched-vendor-inventory",
                    messageSupplier = { "No single catalog option for vendorInventoryId during case measurements sync" },
                    metadataSupplier = {
                        CustomLogDetails.metadata(
                            "vendorInventoryId" to vendorProductMeasurement.vendorInventoryId,
                            "sku" to (vendorProductMeasurement.sku ?: "null"),
                            "brandToken" to brandToken.id,
                        )
                    },
                )
                skipReasons.add(SkipReason.UNMATCHED)
                return@mapNotNull null
            }
            val vendorCaseMeasurements = vendorProductMeasurement.caseMeasurements
            if (vendorCaseMeasurements == null || vendorProductMeasurement.vendorInventoryId in bundleVendorInventoryIds) {
                skipReasons.add(SkipReason.FILTERED)
                return@mapNotNull null
            }
            MatchedVendorMeasurement(
                optionToken = optionToken,
                productToken = vendorMatch.productToken,
                vendorCaseMeasurements = vendorCaseMeasurements,
            )
        }
        val changedOptions = mutableListOf<ChangedOption>()
        val vendorMeasurementsByOptionToken = matchedVendorMeasurements.groupBy { it.optionToken }
        for ((optionToken, vendorMeasurementsForOption) in vendorMeasurementsByOptionToken) {
            val earlierVendorCaseMeasurements = earlierVendorCaseMeasurementsByOptionToken[optionToken].orEmpty()
            val distinctVendorCaseMeasurements = earlierVendorCaseMeasurements +
                vendorMeasurementsForOption.mapToSet { it.vendorCaseMeasurements }
            if (earlierVendorCaseMeasurements.size > 1) continue
            if (distinctVendorCaseMeasurements.size > 1) {
                slowLogger.warn(
                    key = "case-measurements-conflicting-vendor-measurements",
                    messageSupplier = { "Skipping case measurements write for option with conflicting vendor measurements" },
                    metadataSupplier = {
                        CustomLogDetails.metadata(
                            "productOptionToken" to optionToken.id,
                            "brandToken" to brandToken.id,
                        )
                    },
                )
                skipReasons.add(SkipReason.CONFLICTING)
                continue
            }
            if (earlierVendorCaseMeasurements.isNotEmpty()) continue
            val agreedVendorCaseMeasurements = distinctVendorCaseMeasurements.single()
            if (hasSameCaseMeasurements(catalogCaseMeasurementsByOptionToken[optionToken], agreedVendorCaseMeasurements)) {
                skipReasons.add(SkipReason.UNCHANGED)
                continue
            }
            changedOptions.add(
                ChangedOption(
                    optionToken = optionToken,
                    productToken = vendorMeasurementsForOption.first().productToken,
                    vendorCaseMeasurements = agreedVendorCaseMeasurements,
                ),
            )
        }
        val jobs = changedOptions
            .groupBy { it.productToken }
            .map { (productToken, changedOptionsForProduct) ->
                FulfillmentUpdateProductCaseMeasurementsJob(
                    brandToken = brandToken,
                    productToken = productToken,
                    updates = changedOptionsForProduct.map { changedOption ->
                        ProductOptionCaseMeasurements(
                            productOptionToken = changedOption.optionToken,
                            caseMeasurements = changedOption.vendorCaseMeasurements,
                        )
                    },
                )
            }
        return DiffResult(
            jobs = jobs,
            skipCountByReason = skipReasons.groupingBy { it }.eachCount(),
            vendorCaseMeasurementsByOptionToken = vendorMeasurementsByOptionToken.mapValues { (_, measurements) ->
                measurements.mapToSet { it.vendorCaseMeasurements }
            },
        )
    }

    private fun uniqueOptionMatchByVendorInventoryId(
        vendorMatches: List<ProductVendorMatch>,
        brandOptionTokens: Set<Token<PRODUCT_OPTION>>,
    ): Map<String, ProductVendorMatch> = vendorMatches.asSequence()
        .filter { it.productOptionToken in brandOptionTokens }
        .groupBy { it.vendorInventoryId }
        .mapNotNullValues { (_, matches) -> matches.distinct().singleOrNull() }

    private fun hasSameCaseMeasurements(
        catalogCaseMeasurements: Measurements?,
        vendorCaseMeasurements: Measurements,
    ): Boolean {
        if (catalogCaseMeasurements == null) return false
        return catalogCaseMeasurements.massUnit == vendorCaseMeasurements.massUnit &&
            catalogCaseMeasurements.distanceUnit == vendorCaseMeasurements.distanceUnit &&
            catalogCaseMeasurements.weight == vendorCaseMeasurements.weight &&
            catalogCaseMeasurements.length == vendorCaseMeasurements.length &&
            catalogCaseMeasurements.width == vendorCaseMeasurements.width &&
            catalogCaseMeasurements.height == vendorCaseMeasurements.height
    }
}
