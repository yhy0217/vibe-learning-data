package com.faire.layout.retailer_assistant

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.BatchFetchRetailerAssistantProductsAndBrandsRequest
import com.faire.proto.data.RetailerAssistantBrand
import com.faire.proto.data.RetailerAssistantProduct
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val VISIBLE_PRODUCT = "p_visible"
private const val HIDDEN_PRODUCT = "p_hidden"
private const val PRODUCT_BRAND = "b_product"
private const val REQUESTED_BRAND = "b_requested"
private const val INACTIVE_BRAND = "b_inactive"

@TagProductArea(ProductArea.AI_TOOLS)
internal class RetailerAssistantResponseProducerTest {
    private val producer = RetailerAssistantResponseProducer()

    private val visibleProduct = RetailerAssistantProduct(
        productToken = VISIBLE_PRODUCT,
        basic = RetailerAssistantProduct.Basic(brandToken = PRODUCT_BRAND),
    )

    private val brandsByToken: Map<Token<BRAND>, RetailerAssistantBrand> =
        listOf(PRODUCT_BRAND, REQUESTED_BRAND).associate { it.toToken<BRAND>() to RetailerAssistantBrand() }

    @Test
    fun `reports each hidden or unknown token once in request order`() {
        val response = producer.produces(
            request = BatchFetchRetailerAssistantProductsAndBrandsRequest(
                productTokens = listOf(HIDDEN_PRODUCT, VISIBLE_PRODUCT, "p_unknown", HIDDEN_PRODUCT),
                brandTokens = listOf(INACTIVE_BRAND, REQUESTED_BRAND, "b_unknown", INACTIVE_BRAND),
            ),
            products = listOf(visibleProduct),
            brandsByToken = brandsByToken,
        )

        assertThat(response.hiddenOrUnknownProductTokens).containsExactly(HIDDEN_PRODUCT, "p_unknown")
        assertThat(response.hiddenOrUnknownBrandTokens).containsExactly(INACTIVE_BRAND, "b_unknown")
    }

    @Test
    fun `returns the assembled products and brands`() {
        val response = producer.produces(
            request = BatchFetchRetailerAssistantProductsAndBrandsRequest(
                productTokens = listOf(VISIBLE_PRODUCT),
                brandTokens = listOf(REQUESTED_BRAND),
            ),
            products = listOf(visibleProduct),
            brandsByToken = brandsByToken,
        )

        assertThat(response.productsByToken).containsOnlyKeys(VISIBLE_PRODUCT)
        assertThat(response.brandsByToken).containsOnlyKeys(PRODUCT_BRAND, REQUESTED_BRAND)
        assertThat(response.hiddenOrUnknownProductTokens).isEmpty()
        assertThat(response.hiddenOrUnknownBrandTokens).isEmpty()
    }
}
