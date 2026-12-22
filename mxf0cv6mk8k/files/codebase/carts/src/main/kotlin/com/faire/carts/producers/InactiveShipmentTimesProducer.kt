package com.faire.carts.producers

import com.faire.carts.CoreCartSetting.ENABLE_ONE_SHIPMENT_PER_SHIP_DATE_RETAILER_261103
import com.faire.carts.ValidatedGetCartRequest
import com.faire.carts.persistence.CartItemQueries
import com.faire.carts.update.CartItemShipmentKeyResolver
import com.faire.carts.v2.BrandCartShipmentKey
import com.faire.carts.v2.BrandCartShipmentsCalculator
import com.faire.carts.v2.CartProductLoader
import com.faire.carts.v2.CartRetailer
import com.faire.carts.v2.PreorderMinimumGroupingLoader
import com.faire.carts.v2.SeparateOrderMinimums
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.mapToSet
import com.faire.common.toDateTime
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.CurrentUser
import com.faire.localization.LocaleKey
import com.faire.persistence.Transactor
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.carts.BrandCart
import com.faire.proto.data.CartItem
import com.faire.proto.data.ProductOption.OrderabilityType.PREORDER
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val MAX_RETAILER_REMOVED_ITEMS = 100

internal data class InactiveShipmentTimes(
    val lastModifiedAtByBrand: Map<Token<BRAND>, Map<BrandCartShipmentKey, Long>>,
)

@Singleton
@TagProductArea(ProductArea.CART)
internal class InactiveShipmentTimesProducer @Inject constructor(
    private val transactor: Transactor,
    private val cartProductLoader: CartProductLoader,
    private val cartItemShipmentKeyResolver: CartItemShipmentKeyResolver,
    private val brandCartShipmentsCalculator: BrandCartShipmentsCalculator,
    private val preorderMinimumGroupingLoader: PreorderMinimumGroupingLoader,
    private val settings: Settings,
) : Producer {
    @Produces
    fun produces(
        brandCarts: List<BrandCart>,
        validatedGetCartRequest: ValidatedGetCartRequest,
        cartRetailer: CartRetailer,
        @CurrentUser localeKey: LocaleKey,
    ): InactiveShipmentTimes {
        val separateMinimumsBrandCarts = separateMinimumsBrandCartsWithLivePreorder(brandCarts)
        val savedForLaterTimes = separateMinimumsBrandCarts.flatMap { brandCart ->
            brandCart.items.filter { it.savedForLater == true }.mapNotNull { it.toInactiveShipmentTime() }
        }
        val retailerRemovedTimes = loadRetailerRemovedTimes(
            brandTokens = separateMinimumsBrandCarts.mapToSet { it.brandToken!!.toToken<BRAND>() },
            validatedGetCartRequest = validatedGetCartRequest,
            cartRetailer = cartRetailer,
            localeKey = localeKey,
        )
        return InactiveShipmentTimes(
            lastModifiedAtByBrand = (savedForLaterTimes + retailerRemovedTimes)
                .groupBy { it.brandToken }
                .mapValues { (_, times) ->
                    times.groupBy({ it.shipmentKey }, { it.lastModifiedAtMillis }).mapValues { (_, millis) -> millis.max() }
                },
        )
    }

    private fun CartItem.toInactiveShipmentTime(): InactiveShipmentTime? {
        val lastModifiedAtMillis = lastModifiedByRetailerAt ?: return null
        return InactiveShipmentTime(
            brandToken = brandToken!!.toToken(),
            shipmentKey = brandCartShipmentsCalculator.shipmentKey(
                isPreorder = preordered == true,
                expectedShipDate = expectedShipDate,
                expectedShipWindowDays = expectedShipWindowDays,
            ),
            lastModifiedAtMillis = lastModifiedAtMillis,
        )
    }

    private fun loadRetailerRemovedTimes(
        brandTokens: Set<Token<BRAND>>,
        validatedGetCartRequest: ValidatedGetCartRequest,
        cartRetailer: CartRetailer,
        localeKey: LocaleKey,
    ): List<InactiveShipmentTime> {
        if (brandTokens.isEmpty()) return listOf()

        val removedRows = transactor.callPrimaryReadOnly { session ->
            CartItemQueries.findRetailerRemovedItemEditTimes(
                session = session,
                cartToken = validatedGetCartRequest.cartToken,
                brandTokens = brandTokens,
                maxResults = MAX_RETAILER_REMOVED_ITEMS,
            )
        }
        if (removedRows.isEmpty()) return listOf()

        val productOptions = cartProductLoader.loadCartProductOptionsForRetrieval(
            productOptionTokens = removedRows.mapToSet { (productOptionToken, _) -> productOptionToken },
            localeKey = localeKey,
        )
        val keepsStartedPreorderWindows = settings.get(cartRetailer.token, ENABLE_ONE_SHIPMENT_PER_SHIP_DATE_RETAILER_261103)
        return removedRows.mapNotNull { (productOptionToken, lastModifiedAt) ->
            val productOption = productOptions[productOptionToken] ?: return@mapNotNull null
            InactiveShipmentTime(
                brandToken = productOption.brandToken,
                shipmentKey = cartItemShipmentKeyResolver.resolve(
                    isPreorder = productOption.orderabilityType == PREORDER,
                    expectedShipDate = productOption.expectedShipDate?.toDateTime(),
                    expectedShipWindowDays = productOption.expectedShipWindowDays,
                    keepsStartedPreorderWindows = keepsStartedPreorderWindows,
                ),
                lastModifiedAtMillis = lastModifiedAt?.millis ?: return@mapNotNull null,
            )
        }
    }

    private fun separateMinimumsBrandCartsWithLivePreorder(brandCarts: List<BrandCart>): List<BrandCart> {
        val candidates = brandCarts.filter { it.hasLivePreorderItem() }
        if (candidates.isEmpty()) return listOf()

        val preorderMinimumGroupings = preorderMinimumGroupingLoader.load(
            candidates.map { it.brandToken!!.toToken<BRAND>() },
        )
        return candidates.filter { brandCart ->
            SeparateOrderMinimums.isEnabled(
                preorderMinimumGrouping = preorderMinimumGroupings.getValue(brandCart.brandToken!!.toToken()),
                fbfBenefitsType = brandCart.fulfilledByFaireBenefitsType,
            )
        }
    }

    private fun BrandCart.hasLivePreorderItem(): Boolean {
        return items.any { it.preordered == true && it.savedForLater != true && (it.quantity ?: 0) > 0 }
    }

    private data class InactiveShipmentTime(
        val brandToken: Token<BRAND>,
        val shipmentKey: BrandCartShipmentKey,
        val lastModifiedAtMillis: Long,
    )
}
