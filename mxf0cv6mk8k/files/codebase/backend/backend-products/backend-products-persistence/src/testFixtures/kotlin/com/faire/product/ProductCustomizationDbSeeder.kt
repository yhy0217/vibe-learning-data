package com.faire.product

import com.faire.catalogs.products.ProductCustomizationEvent
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_CUSTOMIZATION
import com.faire.persistence.Transactor
import com.faire.products.inventory.InventoryQuantity
import com.faire.proto.data.ProductCustomizationTypeEnum.CustomizationType
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
class ProductCustomizationDbSeeder @Inject internal constructor(
    private val transactor: Transactor,
) {
    fun seed(productToken: Token<PRODUCT>): Token<PRODUCT_CUSTOMIZATION> =
        transactor.callPrimary { session ->
            val customization = DbBackendProductCustomization(
                dbProduct = ProductQueries.findByToken(session, productToken),
            )
            session.save(customization)
            customization.token
        }

    fun seedWithFieldName(
        productToken: Token<PRODUCT>,
        fieldName: String,
        type: CustomizationType,
    ): Token<PRODUCT_CUSTOMIZATION> =
        transactor.callPrimary { session ->
            val dbProduct = ProductQueries.findByToken(session, productToken)
            val customization = DbBackendProductCustomization(dbProduct)
            customization.sync(
                ProductCustomizationEvent(
                    token = customization.token,
                    version = 0,
                    productToken = productToken,
                    brandToken = dbProduct.brandToken,
                    type = type,
                    required = false,
                    minOrderQuantity = InventoryQuantity.Quantity(1),
                    instructions = "",
                    retailerInputMaxChars = 255,
                    active = true,
                    localizedData = listOf(),
                    additionalChargeAmount = listOf(),
                    fieldName = fieldName,
                ),
            )
            session.save(customization)
            customization.token
        }
}
