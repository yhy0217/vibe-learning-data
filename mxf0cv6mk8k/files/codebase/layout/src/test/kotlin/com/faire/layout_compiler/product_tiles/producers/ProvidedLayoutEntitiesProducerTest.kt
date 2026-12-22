package com.faire.layout_compiler.product_tiles.producers

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.ProductForEnrichment
import com.faire.proto.data.LayoutProduct
import com.faire.proto.layout.LayoutBrand
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.RETAILER_LAYOUT_ELEMENTS)
internal class ProvidedLayoutEntitiesProducerTest {
    private val producer = ProvidedLayoutEntitiesProducer()

    @Test
    fun `includes only distinct surviving products in first-seen order`() {
        val survivingFirstToken = Token.generate<PRODUCT>()
        val droppedToken = Token.generate<PRODUCT>()
        val survivingSecondToken = Token.generate<PRODUCT>()
        val brand = LayoutBrand(token = Token.generate<BRAND>().id)
        val extraBrand = LayoutBrand(token = Token.generate<BRAND>().id)

        val survivingFirst = LayoutProduct(token = survivingFirstToken.id)
        val dropped = LayoutProduct(token = droppedToken.id)
        val survivingSecond = LayoutProduct(token = survivingSecondToken.id)

        val result = producer.produces(
            products = listOf(
                ProductForEnrichment(token = survivingFirstToken, impressionId = "imp-1"),
                ProductForEnrichment(token = survivingSecondToken, impressionId = "imp-2"),
                ProductForEnrichment(token = survivingFirstToken, impressionId = "imp-3"),
            ),
            productAndBrandPairByToken = mapOf(
                survivingFirstToken to (survivingFirst to brand),
                droppedToken to (dropped to brand),
                survivingSecondToken to (survivingSecond to brand),
            ),
            brandsByToken = mapOf(Token.generate<BRAND>() to extraBrand),
        )!!

        with(result) {
            assertThat(products).containsExactly(survivingFirst, survivingSecond)
            assertThat(brands).contains(extraBrand, brand)
        }
    }

    @Test
    fun `returns empty products while preserving brands when no products survive`() {
        val droppedToken = Token.generate<PRODUCT>()
        val brand = LayoutBrand(token = Token.generate<BRAND>().id)
        val extraBrandToken = Token.generate<BRAND>()
        val extraBrand = LayoutBrand(token = extraBrandToken.id)

        val result = producer.produces(
            products = listOf(),
            productAndBrandPairByToken = mapOf(
                droppedToken to (LayoutProduct(token = droppedToken.id) to brand),
            ),
            brandsByToken = mapOf(extraBrandToken to extraBrand),
        )!!

        with(result) {
            assertThat(products).isEmpty()
            assertThat(brands).containsExactlyInAnyOrder(extraBrand, brand)
        }
    }

    @Test
    fun `skips surviving product tokens absent from pre-loaded map`() {
        val loadedToken = Token.generate<PRODUCT>()
        val missingToken = Token.generate<PRODUCT>()
        val loadedProduct = LayoutProduct(token = loadedToken.id)
        val brand = LayoutBrand(token = Token.generate<BRAND>().id)

        val result = producer.produces(
            products = listOf(
                ProductForEnrichment(token = missingToken, impressionId = "imp-missing"),
                ProductForEnrichment(token = loadedToken, impressionId = "imp-loaded"),
            ),
            productAndBrandPairByToken = mapOf(
                loadedToken to (loadedProduct to brand),
            ),
            brandsByToken = mapOf(),
        )!!

        assertThat(result.products).containsExactly(loadedProduct)
    }
}
