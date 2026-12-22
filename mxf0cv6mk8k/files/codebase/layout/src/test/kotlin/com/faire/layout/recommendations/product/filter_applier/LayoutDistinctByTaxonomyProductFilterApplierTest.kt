package com.faire.layout.recommendations.product.filter_applier

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.product.ProductsCache
import com.faire.proto.data.Product
import com.faire.proto.data.TaxonomyType
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.LAYOUT_SERVICE)
internal class LayoutDistinctByTaxonomyProductFilterApplierTest {
    private val productsCache = mockk<ProductsCache>()

    @Test
    fun `keeps the first product per taxonomy type, preserving input order`() {
        val apparel = TaxonomyType(token = Token.generate<TAXONOMY_TYPE>().id)
        val food = TaxonomyType(token = Token.generate<TAXONOMY_TYPE>().id)
        val firstApparel = Token.generate<PRODUCT>()
        val firstFood = Token.generate<PRODUCT>()
        val secondApparel = Token.generate<PRODUCT>()
        val secondFood = Token.generate<PRODUCT>()
        stubProducts(
            firstApparel to apparel,
            firstFood to food,
            secondApparel to apparel,
            secondFood to food,
        )

        val result = applier().filter(
            listOf(firstApparel, firstFood, secondApparel, secondFood),
        )

        assertThat(result).containsExactly(firstApparel, firstFood)
    }

    @Test
    fun `caps the result at maxProducts after deduping`() {
        val apparel = Token.generate<PRODUCT>()
        val food = Token.generate<PRODUCT>()
        val decor = Token.generate<PRODUCT>()
        stubProducts(
            apparel to TaxonomyType(token = Token.generate<TAXONOMY_TYPE>().id),
            food to TaxonomyType(token = Token.generate<TAXONOMY_TYPE>().id),
            decor to TaxonomyType(token = Token.generate<TAXONOMY_TYPE>().id),
        )

        val result = applier(maxProducts = 2).filter(listOf(apparel, food, decor))

        assertThat(result).containsExactly(apparel, food)
    }

    @Test
    fun `drops tokens missing from the products cache`() {
        val present = Token.generate<PRODUCT>()
        val missing = Token.generate<PRODUCT>()
        val alsoPresent = Token.generate<PRODUCT>()
        stubProducts(
            present to TaxonomyType(token = Token.generate<TAXONOMY_TYPE>().id),
            alsoPresent to TaxonomyType(token = Token.generate<TAXONOMY_TYPE>().id),
        )

        val result = applier().filter(listOf(present, missing, alsoPresent))

        assertThat(result).containsExactly(present, alsoPresent)
    }

    private fun applier(maxProducts: Int? = null): LayoutDistinctByTaxonomyProductFilterApplier =
        LayoutDistinctByTaxonomyProductFilterApplier(productsCache, maxProducts)

    private fun stubProducts(vararg entries: Pair<Token<PRODUCT>, TaxonomyType>) {
        val productsByToken = entries.associate { (token, taxonomyType) ->
            token to localizedProduct(token, taxonomyType)
        }
        every { productsCache.getProductsByTokens(any<Collection<Token<PRODUCT>>>()) } returns productsByToken
    }

    private fun localizedProduct(token: Token<PRODUCT>, taxonomyType: TaxonomyType): ProductsCache.LocalizedProduct =
        ProductsCache.LocalizedProduct(
            brandToken = Token.generate<BRAND>(),
            token = token,
            name = "product",
            description = null,
            lifecycleState = Product.LifecycleState.PUBLISHED,
            saleState = Product.State.FOR_SALE,
            preorderable = false,
            bestImage = null,
            images = listOf(),
            taxonomyType = taxonomyType,
            options = setOf(),
        )
}
