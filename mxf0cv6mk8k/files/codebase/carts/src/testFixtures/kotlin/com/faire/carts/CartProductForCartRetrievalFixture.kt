package com.faire.carts

import com.faire.address.Country
import com.faire.carts.v2.CartProductCustomization
import com.faire.carts.v2.CartProductForCartRetrieval
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.common.toDateTime
import com.faire.proto.data.Image
import com.faire.proto.data.Product
import com.faire.proto.data.ProductTesterPrice
import org.joda.time.DateTime

internal object CartProductForCartRetrievalFixture {
    fun create(
        token: Token<PRODUCT> = Token.generate<PRODUCT>(),
        brandToken: Token<BRAND> = Token.generate<BRAND>(),
        name: String? = "Test Product",
        taxonomyTypeToken: Token<TAXONOMY_TYPE>? = Token.generate<TAXONOMY_TYPE>(),
        isOpenSizing: Boolean = false,
        perStyleMinOrderQuantity: Long? = 1L,
        unitMultiplier: Long? = 1L,
        minOrderQuantity: Long? = 1L,
        allowSalesWhenOutOfStock: Boolean? = false,
        nonReturnableReason: Product.NonReturnableReason? = null,
        customizations: List<CartProductCustomization> = listOf(),
        bestImage: Image? = null,
        images: List<Image> = listOf(),
        testerPrices: List<ProductTesterPrice> = listOf(),
        preorderable: Boolean = false,
        makerBestSeller: Boolean = false,
        firstPurchasableAt: DateTime? = 1234567890L.toDateTime(),
        merchandisingType: Product.MerchandisingType? = null,
        madeInCountry: Country? = null,
        isSalesPaused: Boolean = false,
    ): CartProductForCartRetrieval {
        return CartProductForCartRetrieval(
            token = token,
            brandToken = brandToken,
            name = name,
            taxonomyTypeToken = taxonomyTypeToken,
            isOpenSizing = isOpenSizing,
            perStyleMinOrderQuantity = perStyleMinOrderQuantity,
            unitMultiplier = unitMultiplier,
            minOrderQuantity = minOrderQuantity,
            allowSalesWhenOutOfStock = allowSalesWhenOutOfStock,
            nonReturnableReason = nonReturnableReason,
            customizations = customizations,
            bestImage = bestImage,
            images = images,
            testerPrices = testerPrices,
            preorderable = preorderable,
            makerBestSeller = makerBestSeller,
            firstPurchasableAt = firstPurchasableAt,
            merchandisingType = merchandisingType,
            madeInCountry = madeInCountry,
            isSalesPaused = isSalesPaused,
        )
    }
}
