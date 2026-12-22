package com.faire.layout.retailer_assistant

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.LayoutProduct
import com.faire.proto.data.Product
import com.faire.proto.layout.LayoutBrand
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.AI_TOOLS)
internal class RetailerAssistantCandidateProductsProducerTest {
    private val activeBrandToken = Token.generate<BRAND>()
    private val activeBrandsByToken = mapOf(activeBrandToken to LayoutBrand(token = activeBrandToken.id))

    @Test
    fun `keeps published products of active brands, keyed by token in fetched order`() {
        val second = product(activeBrandToken, Product.LifecycleState.PUBLISHED)
        val first = product(activeBrandToken, Product.LifecycleState.PUBLISHED)

        val candidates = RetailerAssistantCandidateProductsProducer().produces(listOf(second, first), activeBrandsByToken)

        assertThat(candidates.values).containsExactly(second, first)
        assertThat(candidates.keys.map { it.id }).containsExactly(second.token, first.token)
    }

    @Test
    fun `drops unpublished products and products of brands that are not active`() {
        val products = listOf(
            product(activeBrandToken, Product.LifecycleState.DRAFT),
            product(Token.generate(), Product.LifecycleState.PUBLISHED),
            product(brandToken = null, lifecycleState = Product.LifecycleState.PUBLISHED),
        )

        assertThat(RetailerAssistantCandidateProductsProducer().produces(products, activeBrandsByToken)).isEmpty()
    }

    private fun product(brandToken: Token<BRAND>?, lifecycleState: Product.LifecycleState): LayoutProduct {
        return LayoutProduct(
            token = Token.generate<PRODUCT>().id,
            brandToken = brandToken?.id,
            lifecycleState = lifecycleState,
        )
    }
}
