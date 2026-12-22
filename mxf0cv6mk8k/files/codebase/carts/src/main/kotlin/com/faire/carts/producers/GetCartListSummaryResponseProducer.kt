package com.faire.carts.producers

import com.faire.carts.producers.BrandCartCheckoutBlockedReasonProducer.CheckoutBlockedReason
import com.faire.carts.producers.qualifiers.CheckoutSummaryBrandCarts
import com.faire.carts.proto.GetCartListSummaryResponse
import com.faire.common.Token
import com.faire.common.TokenType.BRAND_CART
import com.faire.localization.MoneyFormatter
import com.faire.localization.MoneyFormatter.ShowCents.NONZERO
import com.faire.localization.StringTranslator
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.carts.BrandCart
import com.faire.proto.carts.InternalCartSummaryResponse
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class GetCartListSummaryResponseProducer @Inject constructor(
    private val stringTranslator: StringTranslator,
    private val moneyFormatter: MoneyFormatter,
) : Producer {
    @Produces
    fun produces(
        cartSummary: InternalCartSummaryResponse,
        checkoutBlockedReasonByBrandCartToken: Map<Token<BRAND_CART>, CheckoutBlockedReason>,
        @CheckoutSummaryBrandCarts brandCarts: List<BrandCart>,
        selectedBrandsCount: Int,
    ): GetCartListSummaryResponse {
        return GetCartListSummaryResponse(
            title = if (selectedBrandsCount > 0) {
                getSummaryTitleWithMultiSelect(selectedBrandsCount)
            } else {
                getSummaryTitle(numBrands = cartSummary.brandTokensReadyToCheckout.size)
            },
            subtitle = getSubtitle(checkoutBlockedReasonByBrandCartToken),
            promoText = cartSummary.numPromosApplied?.let { getPromoText(it, cartSummary) },
            checkoutButtonText = getCheckoutButtonText(cartSummary.brandTokensReadyToCheckout.size),
            total = cartSummary.total,
            totalAfterDiscounts = cartSummary.totalAfterDiscounts.takeIf { it != cartSummary.total },
            brandTokensReadyToCheckout = cartSummary.brandTokensReadyToCheckout,
            allSelectedBrandCartsAreSavedForLater = brandCarts.all { it.state == BrandCart.State.SAVED_FOR_LATER },
        )
    }

    private fun getSummaryTitle(numBrands: Int): String {
        require(numBrands >= 0) { "numBrands must be non-negative" }

        return stringTranslator.get("cart_redesign.list_summary.title.v2", mapOf("count" to numBrands))
    }

    private fun getSummaryTitleWithMultiSelect(selectedBrandsCount: Int): String {
        require(selectedBrandsCount >= 0) { "selectedBrandsCount must be non-negative" }

        return stringTranslator.get("cart_redesign.list_summary.summaryResponseTitle", selectedBrandsCount)
    }

    private fun getSubtitle(
        checkoutBlockedReasonByBrandCartToken: Map<Token<BRAND_CART>, CheckoutBlockedReason>,
    ): String? {
        val numBrandsBelowMinimum = checkoutBlockedReasonByBrandCartToken.values.count { it is CheckoutBlockedReason.BelowMinimum }

        return if (numBrandsBelowMinimum == 0) {
            null // we don't want to show a subtitle if there are no brands below minimum
        } else {
            stringTranslator.get("cart_redesign.list_summary.subtitle", numBrandsBelowMinimum)
        }
    }

    private fun getPromoText(numPromosApplied: Int, cartSummary: InternalCartSummaryResponse): String? {
        val firstOrderIncentiveBps = cartSummary.firstOrderIncentiveBps
        val tieredIncentiveProgress = TieredIncentiveProgressResolver.resolve(cartSummary)
        return when {
            numPromosApplied > 1 ->
                stringTranslator.get("cart_redesign.list_summary.promo_message", mapOf("count" to numPromosApplied))
            tieredIncentiveProgress != null -> getTieredPromoText(tieredIncentiveProgress)
            firstOrderIncentiveBps != null ->
                stringTranslator.get("cart_redesign.list_summary.promo_message.foi", firstOrderIncentiveBps / 100)
            numPromosApplied == 1 ->
                stringTranslator.get("cart_redesign.list_summary.promo_message", mapOf("count" to numPromosApplied))
            else -> null
        }
    }

    private fun getTieredPromoText(progress: TieredIncentiveProgress): String {
        return if (progress.remainingBrandCount > 0) {
            stringTranslator.get(
                "cart_redesign.list_summary.promo_message.tiered.add_brands",
                mapOf(
                    "count" to progress.remainingBrandCount,
                    "amount" to moneyFormatter.format(progress.additionalAmount, showCents = NONZERO),
                ),
            )
        } else {
            stringTranslator.get(
                "cart_redesign.list_summary.promo_message.tiered.earned",
                mapOf("amount" to moneyFormatter.format(progress.maxAmount, showCents = NONZERO)),
            )
        }
    }

    private fun getCheckoutButtonText(numBrands: Int): String {
        require(numBrands >= 0) { "numBrands must be non-negative" }

        return stringTranslator.get(
            "cart_redesign.list_summary.checkoutButtonCtaText",
            mapOf("count" to numBrands),
        )
    }
}
