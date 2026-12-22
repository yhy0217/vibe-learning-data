package com.faire.carts.emulator

import com.faire.carts.v2.CartProductCustomization
import com.faire.catalogs.products.ProductEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_CUSTOMIZATION
import com.faire.core.event.SingleEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.ShippingWindow
import com.faire.proto.data.Product
import com.faire.proto.data.ProductTesterPrice
import com.faire.proto.geo.GeoConstraint
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * In-memory product database, used by the carts service emulator.
 */
@TagProductArea(ProductArea.CART)
@Singleton
internal class InMemoryCartProductDb @Inject constructor() : SingleEventConsumer<ProductEvent> {

    private val productEvents: MutableMap<Token<PRODUCT>, ProductEvent> = mutableMapOf()
    private val customizationToProductToken: MutableMap<Token<PRODUCT_CUSTOMIZATION>, Token<PRODUCT>> = mutableMapOf()

    override fun consume(event: ProductEvent) {
        productEvents[event.token] = event
        storeCustomizationTokens(event)
    }

    fun loadCartProductsForUpdate(
        productTokens: Collection<Token<PRODUCT>>,
    ): Map<Token<PRODUCT>, InMemoryCartProduct> {
        return productTokens.associateWith { token ->
            val event = productEvents.getValue(token)
            val expectedShipDate = event.expectedShipDate
            val expectedShipWindowDays = event.expectedShipWindowDays

            InMemoryCartProduct(
                token = token,
                brandToken = event.brandToken,
                name = event.name,
                isOpenSizing = event.perStyleMinOrderQuantity > 0,
                perStyleMinOrderQuantity = event.perStyleMinOrderQuantity,
                customizations = event.customizations.map { it.toCartProductCustomization(event.brandToken, event.token) },
                preorderable = event.preorderable,
                expectedShipWindow = if (expectedShipDate != null && expectedShipWindowDays != null) {
                    ShippingWindow(expectedShipDate, expectedShipWindowDays)
                } else {
                    null
                },
                custom = event.custom,
                isDeleted = event.lifecycleState == Product.LifecycleState.SOFT_DELETED,
                testerPrices = event.testerPrices.map { it.toProductTesterPrice() },
                merchandisingType = event.merchandisingType,
            )
        }
    }

    fun loadProductCustomizations(
        productCustomizationTokens: Collection<Token<PRODUCT_CUSTOMIZATION>>,
    ): Map<Token<PRODUCT_CUSTOMIZATION>, CartProductCustomization> {
        return productCustomizationTokens.associateWith { customizationToken ->
            val productToken = customizationToProductToken.getValue(customizationToken)
            val event = productEvents.getValue(productToken)
            event.customizations
                .single { it.token == customizationToken }
                .toCartProductCustomization(event.brandToken, event.token)
        }
    }

    fun getState(): MutableMap<Token<PRODUCT>, ProductEvent> = productEvents

    fun setState(events: Map<Token<PRODUCT>, ProductEvent>) {
        productEvents.clear()
        productEvents.putAll(events)
        for (event in events.values) {
            storeCustomizationTokens(event)
        }
    }

    private fun storeCustomizationTokens(event: ProductEvent) {
        customizationToProductToken.putAll(event.customizations.associate { it.token to event.token })
    }
}

fun ProductEvent.Customization.toCartProductCustomization(
    brandToken: Token<BRAND>,
    productToken: Token<PRODUCT>,
): CartProductCustomization {
    return CartProductCustomization(
        token = this.token,
        brandToken = brandToken,
        minOrderQuantity = this.minOrderQuantity,
        additionalCharges = this.additionalCharges,
        active = this.active,
        productToken = productToken,
        required = this.required,
    )
}

fun ProductEvent.TesterPrice.toProductTesterPrice(): ProductTesterPrice {
    return ProductTesterPrice(
        geoConstraint = GeoConstraint(country = this.country?.iso3166alpha3, countryGroup = this.countryGroup),
        testerPrice = this.testerPrice,
    )
}

internal data class InMemoryCartProduct(
    val token: Token<PRODUCT>,
    val brandToken: Token<BRAND>,
    val name: String,
    val isOpenSizing: Boolean,
    val perStyleMinOrderQuantity: Long,
    val customizations: List<CartProductCustomization>,
    val preorderable: Boolean,
    val expectedShipWindow: ShippingWindow?,
    val custom: Boolean,
    val isDeleted: Boolean,
    val testerPrices: List<ProductTesterPrice>,
    val merchandisingType: Product.MerchandisingType?,
)
