package com.faire.carts.emulator

import com.faire.catalogs.products.ProductOptionEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.event.SingleEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.ShippingWindow
import com.faire.core.session.CurrentUser
import com.faire.localization.LocaleKey
import com.faire.proto.data.Product
import com.faire.proto.data.ProductOption
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.scope.ActionScoped

@TagProductArea(ProductArea.CART)
@Singleton
internal class InMemoryCartProductOptionDb @Inject constructor(
    @CurrentUser private val localeKeyProvider: ActionScoped<LocaleKey>,
) : SingleEventConsumer<ProductOptionEvent> {

    private val productOptionEvents: MutableMap<Token<PRODUCT_OPTION>, ProductOptionEvent> = mutableMapOf()

    override fun consume(event: ProductOptionEvent) {
        productOptionEvents[event.token] = event
    }

    fun loadCartProductOptions(
        productOptionTokens: Collection<Token<PRODUCT_OPTION>>,
    ): Map<Token<PRODUCT_OPTION>, InMemoryCartProductOption> {
        val localeKey = localeKeyProvider.get()

        return productOptionTokens.associateWith { token ->
            val event = productOptionEvents.getValue(token)
            val expectedShipDate = event.expectedShipDate
            val expectedShipWindowDays = event.expectedShipWindowDays
            val styleName = event.variationFieldsByLocale[localeKey]?.styleName

            InMemoryCartProductOption(
                token = token,
                name = event.name,
                productToken = event.productToken,
                brandToken = event.brandToken,
                styleName = styleName,
                orderabilityType = event.orderabilityType,
                isPreorder = event.orderabilityType == ProductOption.OrderabilityType.PREORDER,
                expectedShipWindow = if (expectedShipDate != null && expectedShipWindowDays != null) {
                    ShippingWindow(expectedShipDate, expectedShipWindowDays)
                } else {
                    null
                },
                isDeleted = event.lifecycleState == Product.LifecycleState.SOFT_DELETED,
                hasTesters = event.hasTesters ?: false,
                isForSale = event.lifecycleState == Product.LifecycleState.PUBLISHED && event.state == Product.State.FOR_SALE,
                tariffCode = event.tariffCode,
                predictedTariffCode = event.predictedTariffCode,
                prices = event.prices,
            )
        }
    }

    fun getState(): MutableMap<Token<PRODUCT_OPTION>, ProductOptionEvent> = productOptionEvents

    fun setState(events: Map<Token<PRODUCT_OPTION>, ProductOptionEvent>) {
        productOptionEvents.clear()
        productOptionEvents.putAll(events)
    }
}

internal data class InMemoryCartProductOption(
    val token: Token<PRODUCT_OPTION>,
    val name: String?,
    val productToken: Token<PRODUCT>,
    val brandToken: Token<BRAND>,
    val styleName: String?,
    val orderabilityType: ProductOption.OrderabilityType?,
    val isPreorder: Boolean,
    val expectedShipWindow: ShippingWindow?,
    val isDeleted: Boolean,
    val hasTesters: Boolean,
    val isForSale: Boolean,
    val tariffCode: String?,
    val predictedTariffCode: String?,
    val prices: List<ProductOption.Price>,
)
