package com.faire.layout.retailer_assistant

import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.LayoutProduct
import com.faire.proto.data.Product
import com.faire.proto.data.ProductCustomization
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.AI_TOOLS)
internal class RetailerAssistantFirstOrderCalculatorTest {
    private val brandToken = "b_brand".toToken<BRAND>()
    private val otherBrandToken = "b_other".toToken<BRAND>()
    private val product = LayoutProduct(token = "p_product", brandToken = brandToken.id)

    @Test
    fun `is a first order only when the retailer has not ordered from the brand`() {
        assertThat(RetailerAssistantFirstOrderCalculator.isFirstOrder(brandToken, setOf(otherBrandToken))).isTrue()
        assertThat(RetailerAssistantFirstOrderCalculator.isFirstOrder(brandToken, setOf(brandToken))).isFalse()
    }

    @Test
    fun `offers free returns on a returnable product the retailer has not ordered from`() {
        assertThat(
            RetailerAssistantFirstOrderCalculator.hasFreeReturnsOnFirstOrder(product, brandToken, setOf(otherBrandToken)),
        ).isTrue()
    }

    @Test
    fun `offers no free returns once the retailer has ordered from the brand`() {
        assertThat(
            RetailerAssistantFirstOrderCalculator.hasFreeReturnsOnFirstOrder(product, brandToken, setOf(brandToken)),
        ).isFalse()
    }

    @Test
    fun `offers no free returns on a non-returnable product`() {
        val nonReturnable = product.copy(nonReturnableReason = Product.NonReturnableReason.HOLIDAY)

        assertThat(
            RetailerAssistantFirstOrderCalculator.hasFreeReturnsOnFirstOrder(nonReturnable, brandToken, setOf()),
        ).isFalse()
    }

    @Test
    fun `offers no free returns when an active customization is required`() {
        val customized = product.copy(
            customizations = listOf(ProductCustomization(token = "pcu_1", required = true, active = true)),
        )

        assertThat(
            RetailerAssistantFirstOrderCalculator.hasFreeReturnsOnFirstOrder(customized, brandToken, setOf()),
        ).isFalse()
    }

    @Test
    fun `ignores required customizations that are inactive`() {
        val customized = product.copy(
            customizations = listOf(ProductCustomization(token = "pcu_1", required = true, active = false)),
        )

        assertThat(
            RetailerAssistantFirstOrderCalculator.hasFreeReturnsOnFirstOrder(customized, brandToken, setOf()),
        ).isTrue()
    }
}
