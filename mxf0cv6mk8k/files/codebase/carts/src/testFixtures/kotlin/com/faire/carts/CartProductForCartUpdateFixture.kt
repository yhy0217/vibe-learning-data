package com.faire.carts

import com.faire.carts.v2.CartProductCustomization
import com.faire.carts.v2.CartProductForCartUpdate
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.protos.ShippingWindow
import com.faire.proto.data.Product
import com.faire.proto.data.ProductTesterPrice

internal object CartProductForCartUpdateFixture {
    fun create(
        token: Token<PRODUCT> = Token.generate<PRODUCT>(),
        brandToken: Token<BRAND> = Token.generate<BRAND>(),
        name: String = "Test Product",
        isOpenSizing: Boolean = false,
        perStyleMinOrderQuantity: Long = if (isOpenSizing) 1L else 0L,
        customizations: List<CartProductCustomization> = listOf(),
        preorderable: Boolean = false,
        expectedShipWindow: ShippingWindow? = null,
        custom: Boolean = false,
        isDeleted: Boolean = false,
        lifecycleState: Product.LifecycleState? = Product.LifecycleState.PUBLISHED,
        testerPrices: List<ProductTesterPrice> = listOf(),
        merchandisingType: Product.MerchandisingType? = Product.MerchandisingType.REGULAR,
    ): CartProductForCartUpdate {
        return CartProductForCartUpdate(
            token = token,
            brandToken = brandToken,
            name = name,
            isOpenSizing = isOpenSizing,
            perStyleMinOrderQuantity = perStyleMinOrderQuantity,
            customizations = customizations,
            preorderable = preorderable,
            expectedShipWindow = expectedShipWindow,
            custom = custom,
            isDeleted = isDeleted,
            lifecycleState = lifecycleState,
            testerPrices = testerPrices,
            merchandisingType = merchandisingType,
        )
    }
}
