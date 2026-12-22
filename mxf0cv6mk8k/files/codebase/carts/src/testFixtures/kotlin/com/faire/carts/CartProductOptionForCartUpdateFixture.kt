package com.faire.carts

import com.faire.carts.v2.CartProductOptionForCartUpdate
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.protos.ShippingWindow
import com.faire.proto.data.Product
import com.faire.proto.data.ProductOption

internal object CartProductOptionForCartUpdateFixture {
    fun create(
        token: Token<PRODUCT_OPTION> = Token.generate<PRODUCT_OPTION>(),
        name: String? = "Test Option",
        productToken: Token<PRODUCT> = Token.generate<PRODUCT>(),
        brandToken: Token<BRAND> = Token.generate<BRAND>(),
        styleName: String? = null,
        englishStyleName: String? = null,
        orderabilityType: ProductOption.OrderabilityType? = null,
        isPreorder: Boolean = false,
        expectedShipWindow: ShippingWindow? = null,
        isDeleted: Boolean = false,
        lifecycleState: Product.LifecycleState? = Product.LifecycleState.PUBLISHED,
        hasTesters: Boolean = false,
        isForSale: Boolean = true,
        tariffCode: String? = null,
        predictedTariffCode: String? = null,
        prices: List<ProductOption.Price> = listOf(),
    ): CartProductOptionForCartUpdate {
        return CartProductOptionForCartUpdate(
            token = token,
            name = name,
            productToken = productToken,
            brandToken = brandToken,
            styleName = styleName,
            englishStyleName = englishStyleName,
            orderabilityType = orderabilityType,
            isPreorder = isPreorder,
            expectedShipWindow = expectedShipWindow,
            isDeleted = isDeleted,
            lifecycleState = lifecycleState,
            hasTesters = hasTesters,
            isForSale = isForSale,
            tariffCode = tariffCode,
            predictedTariffCode = predictedTariffCode,
            prices = prices,
        )
    }
}
