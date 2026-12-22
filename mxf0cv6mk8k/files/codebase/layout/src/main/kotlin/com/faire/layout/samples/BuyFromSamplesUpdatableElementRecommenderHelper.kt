package com.faire.layout.samples

import com.faire.common.DateTimes
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.common.bpsToPercentage
import com.faire.common.mapNotNullToSet
import com.faire.common.toToken
import com.faire.core.time.Clock
import com.faire.direct.FaireDirectDiscountFetcher
import com.faire.layout.LayoutEntitiesProvider
import com.faire.layout.category_page.retailer_layout_recommenders.CategoryPageBuyFromSamplesProductResolver
import com.faire.layout.translator.LayoutElementTranslator
import com.faire.localization.DateFormatter
import com.faire.localization.FaireDateFormat
import com.faire.localization.MoneyFormatter
import com.faire.proto.layout.LayoutRetailer
import com.faire.samples.SampleProductsToBuyRecommender
import com.faire.samples.SampleProductsToBuyRecommender.SampleProduct
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Helper class for BuyFromSampleRequestsRecommender.
 */
@Singleton
class BuyFromSamplesUpdatableElementRecommenderHelper @Inject internal constructor(
    private val sampleProductsToBuyRecommender: SampleProductsToBuyRecommender,
    private val moneyFormatter: MoneyFormatter,
    private val dateFormatter: DateFormatter,
    private val faireDirectDiscountFetcher: FaireDirectDiscountFetcher,
    private val clock: Clock,
    private val layoutEntitiesProvider: LayoutEntitiesProvider,
    private val layoutElementTranslator: LayoutElementTranslator,
) {
    /**
     * LayoutElement-free shared resolution of the buy-from-samples carousel's online update: filters
     * the offline-generated [productTokens] down to products from brands the retailer hasn't ordered
     * from and computes the dynamic title / subtitle copy (including the single-brand Faire Direct
     * incentive variant). Returns null when fewer than [CategoryPageBuyFromSamplesProductResolver.MIN_PRODUCTS]
     * products remain.
     */
    fun resolveUpdate(
        retailerToken: Token<RETAILER>,
        productTokens: List<Token<PRODUCT>>,
        isMultiUserRetailer: Boolean,
    ): BuyFromSamplesCarouselUpdate? {
        val notPurchasedSampledProducts = sampleProductsToBuyRecommender.filterProductsFromOrderedBrands(
            retailerToken = retailerToken,
            maxProducts = CategoryPageBuyFromSamplesProductResolver.MAX_PRODUCTS,
            minProducts = CategoryPageBuyFromSamplesProductResolver.MIN_PRODUCTS,
            productTokens = productTokens,
        ) ?: return null

        val retailer = layoutEntitiesProvider.getLayoutRetailer(retailerToken) ?: return null
        val mainAndDescriptionCopy = getMainTextAndDescription(notPurchasedSampledProducts, retailer, isMultiUserRetailer)
        return BuyFromSamplesCarouselUpdate(
            productTokens = notPurchasedSampledProducts.map { it.token },
            mainText = mainAndDescriptionCopy.mainText,
            descriptionText = mainAndDescriptionCopy.description,
        )
    }

    private fun getMainTextAndDescription(
        products: List<SampleProduct>,
        retailer: LayoutRetailer,
        isMultiUserRetailer: Boolean,
    ): MainTextAndDescription {
        val retailerToken = retailer.token!!.toToken<RETAILER>()
        val now = clock.currentDateTime()
        val brandTokens = products.mapNotNullToSet { it.brandToken }

        // If we're only featuring a single brand
        // check if the retailer is eligible for a Faire Direct incentive with that brand
        val fdIncentiveDiscount = if (brandTokens.size == 1) {
            faireDirectDiscountFetcher.getUnclaimedFaireDirectDiscounts(
                retailerToken = retailerToken,
                brandTokens = brandTokens,
                expiresAfter = now,
            ).singleOrNull()
        } else {
            null
        }

        // No FD incentive to feature, return early
        if (fdIncentiveDiscount == null) {
            val mainText = if (isMultiUserRetailer) {
                "layout.recently_sampled_products_homepage_carousel.multi_users_retailer_main_text"
            } else {
                "layout.recently_sampled_products_homepage_carousel.main_text"
            }
            return MainTextAndDescription(
                mainText = layoutElementTranslator.get(mainText),
                description = null,
            )
        }

        val brandName = layoutEntitiesProvider.getLayoutBrands(brandTokens).single().name!!
        val mainText = layoutElementTranslator.get(
            "layout.recently_sampled_products_homepage_carousel.fd_incentive_main_text",
            brandName,
        )
        val expiry = dateFormatter.format(
            DateTimes.fromMillis(fdIncentiveDiscount.creditExpiresAtDate!!),
            FaireDateFormat.LONG_DATE,
        )
        val percentageOff = fdIncentiveDiscount.amountBps?.bpsToPercentage()

        return if (percentageOff != null && percentageOff != 0.0) {
            MainTextAndDescription(
                mainText = mainText,
                description = layoutElementTranslator.get(
                    "layout.recently_sampled_products_homepage_carousel.fd_incentive_description_text.percentage",
                    percentageOff,
                    moneyFormatter.format(
                        fdIncentiveDiscount.maxAmount!!,
                        showCurrencySymbol = true,
                        showCents = MoneyFormatter.ShowCents.NEVER,
                    ),
                    expiry,
                ),
            )
        } else {
            MainTextAndDescription(
                mainText = mainText,
                description = layoutElementTranslator.get(
                    "layout.recently_sampled_products_homepage_carousel.fd_incentive_description_text.flat_amount",
                    moneyFormatter.format(
                        fdIncentiveDiscount.bonusAmount!!,
                        showCurrencySymbol = true,
                        showCents = MoneyFormatter.ShowCents.NEVER,
                    ),
                    expiry,
                ),
            )
        }
    }

    internal class MainTextAndDescription(val mainText: String, val description: String?)
}

/**
 * LayoutElement-free result of [BuyFromSamplesUpdatableElementRecommenderHelper.resolveUpdate]: the
 * filtered product tokens to render plus the resolved carousel title ([mainText]) and optional
 * subtitle ([descriptionText]).
 */
data class BuyFromSamplesCarouselUpdate(
    val productTokens: List<Token<PRODUCT>>,
    val mainText: String,
    val descriptionText: String?,
)
