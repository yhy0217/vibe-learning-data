package com.faire.carts

import com.faire.carts.v2.CartProductOptionForCartRetrieval
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.products.inventory.InventoryQuantity
import com.faire.proto.data.Image
import com.faire.proto.data.ProductOption
import com.faire.proto.measurements.Measurements

internal object CartProductOptionForCartRetrievalFixture {
    fun create(
        token: Token<PRODUCT_OPTION> = Token.generate<PRODUCT_OPTION>(),
        brandToken: Token<BRAND> = Token.generate<BRAND>(),
        orderabilityType: ProductOption.OrderabilityType = ProductOption.OrderabilityType.IMMEDIATE,
        styleName: String = "Test Style",
        styleGroupName: String? = null,
        expectedShipDate: Long? = null,
        expectedShipWindowDays: Long? = null,
        availableUnits: InventoryQuantity = InventoryQuantity.Quantity(10),
        brandCode: String? = null,
        isPrepack: Boolean = false,
        isDeleted: Boolean = false,
        bestImage: Image? = null,
        sizeIndex: Int? = null,
        soldInPrePacks: Boolean? = null,
        measurements: Measurements? = null,
        caseMeasurements: Measurements? = null,
        isForSale: Boolean = true,
        isSalesPaused: Boolean = false,
    ): CartProductOptionForCartRetrieval {
        return CartProductOptionForCartRetrieval(
            token = token,
            brandToken = brandToken,
            orderabilityType = orderabilityType,
            styleName = styleName,
            styleGroupName = styleGroupName,
            expectedShipDate = expectedShipDate,
            expectedShipWindowDays = expectedShipWindowDays,
            availableUnits = availableUnits,
            brandCode = brandCode,
            isPrepack = isPrepack,
            isDeleted = isDeleted,
            bestImage = bestImage,
            sizeIndex = sizeIndex,
            soldInPrePacks = soldInPrePacks,
            measurements = measurements,
            caseMeasurements = caseMeasurements,
            isForSale = isForSale,
            isSalesPaused = isSalesPaused,
        )
    }
}
