package com.faire.product_detail_page

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.common.toCurrencyUnit
import com.faire.common.toToken
import com.faire.core.logging.LogMetadataKeys
import com.faire.core.logging.Logger
import com.faire.core.logging.SlowLogger
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.compareTo
import com.faire.core.money.currencyUnit
import com.faire.fbf.faire_source.FaireSourceMinimumOrderAmountResolver
import com.faire.layout.persistence.BrandOrderQueries
import com.faire.money.MoneyChanger
import com.faire.persistence.Transactor
import com.faire.proto.data.Brand
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.Retailer
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val slowLogger = SlowLogger(Logger.getLogger(ProductArea.PRODUCT_PAGE))

/**
 * The Layout half of Universal Terms first-order eligibility: the monolith reports the retailer's available credit
 * through [UniversalTermsFirstOrderCreditFetcher], and the brand half (first order with the brand, credit covering the
 * brand minimum) is checked here, so the monolith call is per retailer and cached.
 *
 * The first-order test reproduces the monolith's `isFirstOrderForBrand`, which
 * `RealReturnEligibilityService.getEligibilityForBrands` derives from `OrderQueries.retailerBrandsFirstOrderedAt`.
 * Its predicate — processing order, uncanceled brand order, non-sample — is reproduced exactly in
 * [BrandOrderQueries.hasProcessingNonSampleOrderWithBrand]; see that function for why the looser
 * `firstSuccessfulBrandOrderCreatedAt` must not be used instead.
 */
@Singleton
internal class UniversalTermsFirstOrderEligibilityChecker @Inject constructor(
    private val transactor: Transactor,
    private val universalTermsFirstOrderCreditFetcher: UniversalTermsFirstOrderCreditFetcher,
    private val moneyChanger: MoneyChanger,
    private val faireSourceMinimumOrderAmountResolver: FaireSourceMinimumOrderAmountResolver,
) {
    fun isFirstOrderWithBrand(retailerToken: Token<RETAILER>, brandToken: Token<BRAND>): Boolean {
        return transactor.callReplicaReadOnly { session ->
            !BrandOrderQueries.hasProcessingNonSampleOrderWithBrand(
                session = session,
                retailerToken = retailerToken,
                brandToken = brandToken,
            )
        }
    }

    fun isCreditCoveringBrandMinimum(retailer: Retailer, brand: Brand, brandMinimumOrderAmount: FaireMoney?): Boolean {
        val retailerToken = retailer.token?.toToken<RETAILER>() ?: return false
        val credit by lazy { getAvailableCredit(retailerToken) }
        return runCatching {
            val sharedMinimum = faireSourceMinimumOrderAmountResolver.getSharedMinimumIfEligible(
                brandStatus = brand.fulfilledByFaireStatus,
                retailerToken = retailerToken,
            ) {
                credit?.let { retailer.currency?.toCurrencyUnit() ?: it.currencyUnit() }
            }
            val availableCredit = credit ?: return false
            val minimum = sharedMinimum ?: brandMinimumOrderAmount
            minimum == null || availableCredit >= moneyChanger.convert(minimum, availableCredit.currencyUnit())
        }.onFailure { e ->
            slowLogger.warn(
                key = "pdp-universal-terms-brand-minimum-conversion-failed",
                throwable = e,
                messageSupplier = { "Failed to resolve or compare the order minimum" },
                metadataSupplier = { mapOf(LogMetadataKeys.RETAILER_TOKEN to retailerToken.id) },
            )
        }.getOrDefault(false)
    }

    private fun getAvailableCredit(retailerToken: Token<RETAILER>): FaireMoney? {
        return runCatching {
            // TODO: replace this RPC and cache with replicated data if we keep the Universal Terms treatment.
            universalTermsFirstOrderCreditFetcher.getAvailableCredit(retailerToken)
        }.onFailure { e ->
            slowLogger.warn(
                key = "pdp-universal-terms-first-order-credit-fetch-failed",
                throwable = e,
                messageSupplier = { "Failed to fetch Universal Terms first order credit from the monolith" },
                metadataSupplier = { mapOf(LogMetadataKeys.RETAILER_TOKEN to retailerToken.id) },
            )
        }.getOrNull()
    }
}
