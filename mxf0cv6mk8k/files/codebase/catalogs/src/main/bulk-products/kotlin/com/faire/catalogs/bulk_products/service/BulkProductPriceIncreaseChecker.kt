package com.faire.catalogs.bulk_products.service

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.bpsToRate
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.currencyUnit
import com.faire.core.retrofit.RetrofitResult
import com.faire.core.retrofit.safeExecute
import com.faire.product.PricingSetting
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.Product
import com.faire.proto.data.UserMilestone.BrandMilestone.BULK_UPLOADER_PRICE_CHECK_BANNER_DISMISSED
import com.faire.proto.data.UserMilestone.BrandMilestone.BULK_UPLOADER_PRICE_INCREASED
import com.faire.settings.Settings
import com.faire.users.InternalMilestoneServiceApi
import com.faire.users.internal_service.ResetBrandMilestoneCountRequest
import com.faire.users.internal_service.SetBrandMilestoneRequest
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.apache.http.HttpStatus

private val logger = Logger.getLogger(ProductArea.BRAND_PRICING)

@TagProductArea(ProductArea.BRAND_PRICING)
@Singleton
internal class BulkProductPriceIncreaseChecker @Inject constructor(
    private val settings: Settings,
    private val internalMilestoneServiceApi: InternalMilestoneServiceApi,
) {

    fun checkAndRecordPriceIncrease(
        brandToken: Token<BRAND>,
        originalProduct: Product,
        modifiedProduct: Product,
    ) {
        if (productPriceIncreaseLimitExceeded(originalProduct, modifiedProduct)) {
            logger.info("Proactive Pricing Check: price increase exceeds limit, setting up milestones")
            val setResult = internalMilestoneServiceApi.setBrandMilestones(
                SetBrandMilestoneRequest(
                    brandMilestones = listOf(
                        SetBrandMilestoneRequest.BrandMilestonePair(
                            brandToken = brandToken.id,
                            brandMilestone = BULK_UPLOADER_PRICE_INCREASED,
                        ),
                    ),
                ),
            ).safeExecute()
            if (setResult.isConflict()) {
                logger.warn("Milestone already handled by another worker")
                return
            }
            checkNotNull(setResult.success) { "Failed to set $BULK_UPLOADER_PRICE_INCREASED for brand $brandToken" }

            val resetResult = internalMilestoneServiceApi.resetBrandMilestoneCount(
                ResetBrandMilestoneCountRequest(
                    brandToken = brandToken.id,
                    brandMilestone = BULK_UPLOADER_PRICE_CHECK_BANNER_DISMISSED,
                ),
            ).safeExecute()
            if (resetResult.isConflict()) {
                logger.warn("Milestone already handled by another worker")
                return
            }
            checkNotNull(resetResult.success) {
                "Failed to reset $BULK_UPLOADER_PRICE_CHECK_BANNER_DISMISSED for brand $brandToken"
            }
        }
    }

    private fun productPriceIncreaseLimitExceeded(
        originalProduct: Product,
        updatedProduct: Product,
    ): Boolean {
        val limitBps = settings.get(PricingSetting.PRICING_PARITY_WHOLESALE_PRICE_CHANGE_REMINDER_LIMIT_BPS)
        logger.info("Proactive Pricing Check: running price increase check against limitBps: $limitBps")
        return originalProduct.options.any { originalProductOption ->
            val updatedProductOption = updatedProduct.options.singleOrNull { it.token == originalProductOption.token }

            val originalWholesalePrices = originalProductOption.prices.map { it.wholesalePrice }
            val updatedWholesalePrices = updatedProductOption?.prices?.map { it.wholesalePrice }
            (
                updatedWholesalePrices != null
                    && priceIncreaseLimitExceeded(originalWholesalePrices, updatedWholesalePrices, limitBps)
                )
        }
    }

    private fun priceIncreaseLimitExceeded(
        originalPrices: List<FaireMoney?>,
        updatedPrices: List<FaireMoney?>,
        limitBps: Long,
    ): Boolean {
        return originalPrices.any { originalPrice ->
            val updatedPrice = updatedPrices.singleOrNull { it?.currencyUnit() == originalPrice?.currencyUnit() }
            val originalAmountCents = originalPrice?.amountCents
            val updatedAmountCents = updatedPrice?.amountCents
            if (originalAmountCents != null && updatedAmountCents != null && originalAmountCents != 0L) {
                updatedAmountCents - originalAmountCents >= limitBps.bpsToRate() * originalAmountCents
            } else {
                val originalPriceCurrency = originalPrice?.currency
                when {
                    originalAmountCents == null ->
                        logger.info("Proactive Pricing Check: $originalPriceCurrency original price is null")
                    updatedAmountCents == null ->
                        logger.info("Proactive Pricing Check: $originalPriceCurrency updated price is null")
                    else ->
                        logger.info("Proactive Pricing Check: $originalPriceCurrency original price is zero")
                }
                false
            }
        }
    }
}

private fun RetrofitResult<*, *>.isConflict(): Boolean = response?.code() == HttpStatus.SC_CONFLICT
