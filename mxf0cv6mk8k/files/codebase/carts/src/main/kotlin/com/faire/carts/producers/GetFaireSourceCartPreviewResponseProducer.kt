package com.faire.carts.producers

import com.faire.carts.nudges.FaireSourceCartItemImageSelector
import com.faire.carts.producers.qualifiers.IsInDoubleDashWindow
import com.faire.carts.v2.BrandStats
import com.faire.carts.v2.CartBrand
import com.faire.carts.v2.CartRetailer
import com.faire.carts.v2.FaireSourceInsiderMessaging
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.core.money.coerceAtLeast
import com.faire.core.money.compareTo
import com.faire.core.money.minus
import com.faire.core.money.moneyOf
import com.faire.core.money.sumOrZeroOf
import com.faire.core.session.CurrentUser
import com.faire.fbf.faire_source.FaireSourceMinimumOrderAmountResolver
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.carts.CartItemV2
import com.faire.proto.carts.FaireSourceCheckoutTooltip
import com.faire.proto.carts.GetFaireSourceCartPreviewResponse
import jakarta.inject.Inject
import jakarta.inject.Qualifier
import jakarta.inject.Singleton
import org.joda.money.CurrencyUnit

/**
 * Used to mark nodes that are needed to query whether or not to return a FS cart preview at all.
 */
@Qualifier
@Retention(AnnotationRetention.RUNTIME)
@Target(AnnotationTarget.VALUE_PARAMETER)
annotation class FaireSourceCartQuery

/**
 * Used to denote whether the user has applied a minimum reached filter.
 */
@Qualifier
@Retention(AnnotationRetention.RUNTIME)
@Target(AnnotationTarget.VALUE_PARAMETER)
annotation class MinimumReachedFilterApplied

@Singleton
internal class GetFaireSourceCartPreviewResponseProducer @Inject constructor(
    private val faireSourceMinimumOrderAmountResolver: FaireSourceMinimumOrderAmountResolver,
) : Producer {
    @Produces
    fun produce(
        cartRetailer: CartRetailer,
        @MinimumReachedFilterApplied minimumReachedFilterApplied: Boolean,
        @FaireSourceCartQuery faireSourceBrandCartsMatchQuery: Boolean,
        brands: Map<Token<BRAND>, CartBrand>,
        brandStats: Map<Token<BRAND>, BrandStats>,
        discountedTotalsByBrand: Map<Token<BRAND>, BrandCartPreviewDiscountedTotals>,
        cartItemsV2: List<CartItemV2>,
        tooltip: FaireSourceCheckoutTooltip?,
        faireSourceInsiderMessaging: FaireSourceInsiderMessaging,
        @CurrentUser currencyUnit: CurrencyUnit,
        reviewState: FaireSourceCartReviewState,
        @IsInDoubleDashWindow isInDoubleDashWindow: Boolean,
    ): GetFaireSourceCartPreviewResponse {
        val itemTotal = brandStats.entries.map { (brandToken, stats) ->
            discountedTotalsByBrand[brandToken]?.itemTotal ?: stats.itemTotal
        }.sumOrZeroOf(currencyUnit)
        val totalAfterDiscount = brandStats.entries.map { (brandToken, stats) ->
            discountedTotalsByBrand[brandToken]?.totalAfterAllBrandPromos ?: stats.itemTotal
        }.sumOrZeroOf(currencyUnit)
        val originalItemTotal = brandStats.entries.map { (brandToken, stats) ->
            discountedTotalsByBrand[brandToken]?.originalItemTotal ?: stats.originalItemTotal
        }.sumOrZeroOf(currencyUnit)
        val totalBeforeDiscount = if (originalItemTotal != totalAfterDiscount) {
            originalItemTotal
        } else {
            null
        }
        val fbfOrderMinimumThreshold = faireSourceMinimumOrderAmountResolver.getFaireSourceMinimumOrderAmount(currencyUnit)
        val isMinimumMet = isInDoubleDashWindow || itemTotal >= fbfOrderMinimumThreshold

        // If no faire source carts match the query, then we return an empty response indicating that no card should be
        // shown.
        val returnPreview = cartRetailer.cartToken != null &&
            faireSourceBrandCartsMatchQuery &&
            (!minimumReachedFilterApplied || isMinimumMet)
        if (!returnPreview) return GetFaireSourceCartPreviewResponse()

        val cartItemsV2ByBrandToken = cartItemsV2.groupBy { it.brandToken!!.toToken<BRAND>() }
        // Use the brands map key order (which respects the brand cart sort order) to ensure
        // images are ordered consistently with the brand list in the preview response.
        val imagesLists = brands.keys.mapNotNull { brandToken ->
            cartItemsV2ByBrandToken[brandToken]?.mapNotNull { it.image }
        }
        val images = FaireSourceCartItemImageSelector.takeRoundRobin(imagesLists, maxImages = 5)

        return GetFaireSourceCartPreviewResponse(
            preview = GetFaireSourceCartPreviewResponse.FaireSourceCartPreview(
                brandCount = brands.size.toLong(),
                brands = brands.map { (token, brand) ->
                    GetFaireSourceCartPreviewResponse.FaireSourceCartPreviewBrand(
                        token = token.id,
                        profileImage = brand.profileImage,
                    )
                },
                total = itemTotal,
                totalAfterDiscount = totalAfterDiscount,
                totalBeforeDiscount = totalBeforeDiscount,
                minimumOrderAmount = fbfOrderMinimumThreshold,
                amountBelowMinimum = if (isInDoubleDashWindow) {
                    moneyOf(0L, currencyUnit)
                } else {
                    (fbfOrderMinimumThreshold - itemTotal).coerceAtLeast(0)
                },
                itemCount = cartItemsV2.size.toLong(),
                cartItemImages = images,
                faireSourceCheckoutTooltip = tooltip,
                disableCheckoutButton = tooltip != null,
                insiderLabel = faireSourceInsiderMessaging.insiderLabel,
                reviewInfo = reviewState.reviewInfo,
            ),
        )
    }
}
