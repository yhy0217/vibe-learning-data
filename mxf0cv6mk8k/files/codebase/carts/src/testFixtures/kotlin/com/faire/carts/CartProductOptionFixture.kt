package com.faire.carts

import com.faire.carts.v2.CartProductOption
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.protos.ShippingWindow
import com.faire.proto.data.Image
import com.faire.proto.data.ProductOption
import com.faire.proto.measurements.Measurements

internal object CartProductOptionFixture {
    fun create(
        token: Token<PRODUCT_OPTION> = Token.generate<PRODUCT_OPTION>(),
        untranslatedName: String? = "Untranslated Name",
        name: String? = null,
        productToken: Token<PRODUCT> = Token.generate<PRODUCT>(),
        brandToken: Token<BRAND> = Token.generate<BRAND>(),
        styleName: String? = null,
        styleGroupName: String? = null,
        orderabilityType: ProductOption.OrderabilityType? = ProductOption.OrderabilityType.IMMEDIATE,
        isPreorder: Boolean = false,
        expectedShipWindow: ShippingWindow? = null,
        isDeleted: Boolean = false,
        hasTesters: Boolean = false,
        isForSale: Boolean = true,
        tariffCode: String? = null,
        predictedTariffCode: String? = null,
        prices: List<ProductOption.Price> = listOf(),
        brandCode: String? = null,
        isPrepack: Boolean = false,
        bestImage: Image? = null,
        sizeIndex: Int? = null,
        soldInPrePacks: Boolean? = null,
        measurements: Measurements? = null,
        caseMeasurements: Measurements? = null,
    ): CartProductOption {
        return CartProductOption(
            token = token,
            untranslatedName = untranslatedName,
            name = name,
            productToken = productToken,
            brandToken = brandToken,
            styleName = styleName,
            styleGroupName = styleGroupName,
            orderabilityType = orderabilityType,
            isPreorder = isPreorder,
            expectedShipWindow = expectedShipWindow,
            isDeleted = isDeleted,
            hasTesters = hasTesters,
            isForSale = isForSale,
            tariffCode = tariffCode,
            predictedTariffCode = predictedTariffCode,
            prices = prices,
            brandCode = brandCode,
            isPrepack = isPrepack,
            bestImage = bestImage,
            sizeIndex = sizeIndex,
            soldInPrePacks = soldInPrePacks,
            measurements = measurements,
            caseMeasurements = caseMeasurements,
        )
    }
}
