package com.faire.catalogs.persistence

import com.faire.catalogs.persistence.entities.DbCatalogProductCustomization
import com.faire.catalogs.persistence.entities.DbCatalogProductCustomizationAllowedValue
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_CUSTOMIZATION
import com.faire.common.TokenType.PRODUCT_CUSTOMIZATION_ALLOWED_VALUE
import com.faire.core.cache.WireAdapter
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.products.inventory.InventoryQuantity
import com.faire.proto.data.ProductCustomizationAllowedValue
import com.faire.proto.data.ProductCustomizationTypeEnum.CustomizationType
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCTS_PLATFORM)
internal class DbCatalogProductCustomizationToWireTest {
    @Test
    fun `toWire includes fieldName allowedValues and acceptedFileTypes`() {
        val wireAdapter = mockk<WireAdapter>(relaxed = true)
        val allowedValue = mockk<DbCatalogProductCustomizationAllowedValue>(relaxed = true)
        val allowedValueToken = Token.generate<PRODUCT_CUSTOMIZATION_ALLOWED_VALUE>()
        every { allowedValue.token } returns allowedValueToken
        every { wireAdapter.toWire(allowedValue) } returns ProductCustomizationAllowedValue(
            token = allowedValueToken.id,
            value_ = "Small",
        )

        val entity = mockk<DbCatalogProductCustomization>(relaxed = true)
        val customizationToken = Token.generate<PRODUCT_CUSTOMIZATION>()
        every { entity.token } returns customizationToken
        every { entity.additionalChargeAmounts } returns listOf()
        every { entity.type } returns CustomizationType.LIST
        every { entity.instructions } returns "Choose a size"
        every { entity.fieldName } returns "Size"
        every { entity.allowedValues } returns listOf(allowedValue)
        every { entity.acceptedFileTypes } returns "png,jpg"
        every { entity.retailerInputMaxChars } returns 255L
        every { entity.required } returns true
        every { entity.minOrderQuantity } returns InventoryQuantity.Quantity.Zero
        every { entity.active } returns true
        every { entity.product } returns null
        every { wireAdapter.getDataForLocale(entity, any()) } returns null
        every { entity.toWire(wireAdapter) } answers { callOriginal() }

        val wired = entity.toWire(wireAdapter)

        assertThat(wired.token).isEqualTo(customizationToken.id)
        assertThat(wired.fieldName).isEqualTo("Size")
        assertThat(wired.allowedValues).containsExactly(
            ProductCustomizationAllowedValue(
                token = allowedValueToken.id,
                value_ = "Small",
            ),
        )
        assertThat(wired.acceptedFileTypes).containsExactly("png", "jpg")
    }
}
