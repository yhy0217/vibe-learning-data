package com.faire.shop_integration.converters

import com.faire.common.TokenType.BRAND_ORDER
import com.faire.common.toToken
import com.faire.common.trimToNull
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.FaireMoney
import com.faire.proto.shopify.ShopifyAddress
import com.faire.proto.shopify.ShopifyLineItem
import com.faire.retailers.internal_service.InternalBrandDiscount
import java.math.BigDecimal

@TagProductArea(ProductArea.BRAND_SHOPIFY_ORDER_SYNC)
internal object ShopifyBrandOrderConverterUtils {

    fun populateDiscounts(): List<Discount> {
        return listOf(
            Discount(
                type = InternalBrandDiscount.DiscountType.FLAT_AMOUNT,
                code = "DISCOUNT-CODE",
                flatAmountCents = 5_00L,
                includesFreeShipping = true,
                percentage = null,
            ),
        )
    }

    fun populateShopifyAddress(
        nameParts: NameParts,
        address: String,
    ): ShopifyAddress {
        return ShopifyAddress(
            firstName = nameParts.firstName,
            lastName = nameParts.lastName,
            address1 = address,
            city = "San Francisco",
            company = "Faire Test Store",
            phone = "+1-999-999-9999",
            zip = "94104",
            province = "California",
            provinceCode = "CA",
            country = "United States",
            countryCode = "US",
        )
    }

    fun populateLineItems(): List<LineItem> {
        return listOf(
            LineItem(
                productName = "Regular Product",
                optionName = "",
                quantity = 6L,
                priceCents = 10_00L,
                sku = "REG-123",
                customizations = listOf(),
                includesTester = false,
                testerPriceCents = null,
                posProductExternalId = null,
                posOptionExternalId = null,
                taxItems = listOf(),
                discounts = listOf(),
                unitMultiplier = null,
            ),
            LineItem(
                productName = "Product with tester",
                optionName = "Small",
                quantity = 6L,
                priceCents = 10_00L,
                sku = "tester-product",
                customizations = listOf(),
                includesTester = true,
                testerPriceCents = 5_00L,
                posProductExternalId = null,
                posOptionExternalId = null,
                taxItems = listOf(),
                discounts = listOf(),
                unitMultiplier = null,
            ),
            LineItem(
                productName = "Customized Product",
                optionName = "Small",
                quantity = 6L,
                priceCents = 10_00L,
                customizations = listOf(
                    LineItemCustomization(value = "Can I have 'Red' as my custom upper text?"),
                    LineItemCustomization(value = "Logo upside down"),
                ),
                includesTester = false,
                sku = "0126A",
                testerPriceCents = null,
                posProductExternalId = null,
                posOptionExternalId = null,
                taxItems = listOf(),
                discounts = listOf(),
                unitMultiplier = null,
            ),
        )
    }

    object TestOrderConstants {
        const val TEST_ORDER_TOKEN_STRING = "bo_123fairetestorder"
        val TEST_ORDER_TOKEN = TEST_ORDER_TOKEN_STRING.toToken<BRAND_ORDER>()
    }
}

internal data class NameParts(
    val firstName: String,
    val lastName: String,
)

internal data class LineItemCustomization(
    val label: String? = null,
    val value: String,
    val fileUrl: String? = null,
)

internal fun LineItemCustomization.toShopifyProperty(): ShopifyLineItem.Property {
    val name = label?.trimToNull()?.let { "${ConversionConstants.PROPERTY_CUSTOMIZATION} - $it" }
        ?: ConversionConstants.PROPERTY_CUSTOMIZATION
    return ShopifyLineItem.Property(name, fileUrl?.trimToNull() ?: value)
}

internal data class LineItem(
    val productName: String,
    val optionName: String,
    val quantity: Long,
    val priceCents: Long,
    val sku: String?,
    val customizations: List<LineItemCustomization>,

    val includesTester: Boolean,
    val testerPriceCents: Long?,

    val posProductExternalId: String?,
    val posOptionExternalId: String?,
    val taxItems: List<TaxItem>,
    val discounts: List<ItemDiscount>,
    val unitMultiplier: Long?,
)

internal data class TaxItem(
    val name: String,
    val brandEffectiveAmount: FaireMoney,
    val taxRate: BigDecimal,
)

internal data class Discount(
    val type: InternalBrandDiscount.DiscountType,
    val code: String?,
    val flatAmountCents: Long?,
    val percentage: Double?,
    val includesFreeShipping: Boolean,
)

internal data class ItemDiscount(
    val type: InternalBrandDiscount.DiscountType,
    val flatAmountCents: Long?,
    val percentage: Double?,
)
