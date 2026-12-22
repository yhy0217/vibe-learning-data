package com.faire.layout_compiler.layout_enrichment

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.common.toToken
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.session.RequestInformation
import com.faire.core.time.Clock
import com.faire.layout_compiler.layout_enrichment.GetBrandExclusionsExecutionDurationMetric.Labels.IS_BRAND_INCREMENTALITY_EXCLUSION_RULE_ENABLED
import com.faire.proto.data.FlashSale
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.LayoutProduct
import com.faire.proto.layout.LayoutBrand
import com.faire.search.brands.BrandExclusion
import com.faire.search.brands.BrandExclusionRule
import com.faire.search.brands.createRulesForRetailer
import com.faire.search.brands.incrementality.BrandIncrementalityExclusionRule
import com.faire.search.brands.incrementality.logging.BrandIncrementalityExclusion
import com.faire.search.brands.logging.BrandExclusionRuleHiddenResultLog
import com.faire.search.brands.logging.BrandExclusionRulesHiddenResultsLogger
import com.faire.search.brands.removeExcludedLayoutBrandsAndReturnExclusions
import jakarta.inject.Inject
import jakarta.inject.Singleton

internal class PageLayoutBrandExclusionRulesHelper(
    private val brandExclusionRules: Set<BrandExclusionRule>,
    private val brandIncrementalityExclusionRuleFactory: BrandIncrementalityExclusionRule.Factory,
    private val brandExclusionRulesHiddenResultsLogger: BrandExclusionRulesHiddenResultsLogger,
    private val clock: Clock,
    private val actionScopedRequestInformation: ActionScopedOptional<RequestInformation>,
    private val sourceBrands: Collection<LayoutBrand>,
    private val requestId: String?,
    private val retailerToken: Token<RETAILER>?,
    private val displayPage: LayoutElement.DisplayPage?,
) {
    private val brandExclusions: Map<Token<BRAND>, BrandExclusion> = getBrandExclusions()

    private val loggableExclusions: MutableList<LoggableExclusion> = mutableListOf()

    fun checkExclusionAndMaybeLog(
        brand: LayoutBrand,
        index: Int,
        layoutElementIdentifier: String,
    ): Boolean {
        return checkExclusionAndMaybeLog(brand.token!!, brand.token!!, index, layoutElementIdentifier)
    }

    fun checkExclusionAndMaybeLog(
        flashSale: FlashSale,
        index: Int,
        layoutElementIdentifier: String,
    ): Boolean {
        return checkExclusionAndMaybeLog(flashSale.brandToken!!, flashSale.token!!, index, layoutElementIdentifier)
    }

    fun checkExclusionAndMaybeLog(
        product: LayoutProduct,
        index: Int,
        layoutElementIdentifier: String,
    ): Boolean {
        return checkExclusionAndMaybeLog(product.brandToken!!, product.token!!, index, layoutElementIdentifier)
    }

    fun writeExclusionLogsToKinesis() {
        if (loggableExclusions.isEmpty() || requestId == null || retailerToken == null) return
        brandExclusionRulesHiddenResultsLogger.addRecords(
            loggableExclusions.map { exclusion ->
                buildLogRecord(
                    exclusionRuleName = exclusion.exclusionRuleName,
                    exclusion = exclusion.brandIncrementalityExclusion,
                    retailerToken = retailerToken,
                    currentRequestId = requestId,
                )
            },
        )

        loggableExclusions.clear()
    }

    private fun getBrandExclusions(): Map<Token<BRAND>, BrandExclusion> {
        return if (retailerToken != null) {
            val isBrandIncrementalityExclusionRuleEnabled = displayPage == LayoutElement.DisplayPage.HOMEPAGE

            GetBrandExclusionsExecutionDurationMetric.trackExecutionTime(
                labels = listOf(
                    IS_BRAND_INCREMENTALITY_EXCLUSION_RULE_ENABLED withValue isBrandIncrementalityExclusionRuleEnabled,
                ),
            ) {
                val brandExclusionRules = brandExclusionRules.toMutableSet()
                if (isBrandIncrementalityExclusionRuleEnabled) {
                    brandIncrementalityExclusionRuleFactory.createForRetailer(retailerToken)?.let { brandExclusionRules.add(it) }
                }

                val tokenToBrands = sourceBrands.associateBy { it.token }
                brandExclusionRules
                    .removeExcludedLayoutBrandsAndReturnExclusions(tokenToBrands.values)
                    .second
                    .associateBy { it.brandToken }
            }
        } else {
            mapOf()
        }
    }

    private fun checkExclusionAndMaybeLog(
        brandToken: String,
        itemToken: String,
        index: Int,
        layoutElementIdentifier: String,
    ): Boolean {
        val brandExclusion = brandExclusions[brandToken.toToken()] ?: return false
        maybeLogExclusion(brandExclusion, itemToken, layoutElementIdentifier, index)
        return true
    }

    private fun maybeLogExclusion(
        brandExclusion: BrandExclusion,
        itemToken: String,
        layoutElementIdentifier: String,
        index: Int,
    ) {
        if (actionScopedRequestInformation.getIfInScope()?.isPerfDarkReads == true) return

        if (brandExclusion.shouldLog && requestId != null && retailerToken != null) {
            loggableExclusions.add(
                LoggableExclusion(
                    exclusionRuleName = brandExclusion.ruleName,
                    brandIncrementalityExclusion = BrandIncrementalityExclusion(
                        candidateToken = itemToken,
                        position = index + 1,
                        containerName = layoutElementIdentifier,
                    ),
                ),
            )
        }
    }

    private fun buildLogRecord(
        exclusionRuleName: String,
        exclusion: BrandIncrementalityExclusion,
        retailerToken: Token<RETAILER>,
        currentRequestId: String,
    ): BrandExclusionRuleHiddenResultLog {
        return BrandExclusionRuleHiddenResultLog(
            exclusionRuleName = exclusionRuleName,
            retailerToken = retailerToken.id,
            requestId = currentRequestId,
            candidateToken = exclusion.candidateToken,
            position = exclusion.position,
            pageNumber = exclusion.pageNumber,
            pagePosition = exclusion.pagePosition,
            containerName = exclusion.containerName,
            createdAt = clock.currentInstant(),
            originatingRequestId = null,
        )
    }

    private data class LoggableExclusion(
        val exclusionRuleName: String,
        val brandIncrementalityExclusion: BrandIncrementalityExclusion,
    )

    @Singleton
    class Factory @Inject internal constructor(
        private val brandExclusionRuleFactories: Set<BrandExclusionRule.Factory>,
        private val brandIncrementalityExclusionRuleFactory: BrandIncrementalityExclusionRule.Factory,
        private val actionScopedRequestInformation: ActionScopedOptional<RequestInformation>,
        private val brandExclusionRulesHiddenResultsLogger: BrandExclusionRulesHiddenResultsLogger,
        private val clock: Clock,
    ) {
        fun create(
            brandExclusionRules: Set<BrandExclusionRule>? = null,
            sourceBrands: Collection<LayoutBrand>,
            requestId: String?,
            retailerToken: Token<RETAILER>?,
            displayPage: LayoutElement.DisplayPage?,
        ): PageLayoutBrandExclusionRulesHelper {
            return PageLayoutBrandExclusionRulesHelper(
                brandExclusionRules ?: brandExclusionRuleFactories.createRulesForRetailer(retailerToken),
                brandIncrementalityExclusionRuleFactory,
                brandExclusionRulesHiddenResultsLogger,
                clock,
                actionScopedRequestInformation,
                sourceBrands,
                requestId,
                retailerToken,
                displayPage,
            )
        }
    }
}
