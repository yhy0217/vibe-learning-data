package com.faire.catalogs.products.search.indexer.calculators

import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.brand_product_tags.service.BrandProductTagManager
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.products.search.indexer.calculators.service.IndexedProductTagsStateCalculator
import com.faire.catalogs.products.search.indexer.calculators.service.ProductTagsUpdateProduct
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private object IndexedProductTagsStateCalculatorComponentTestModule : KAbstractModule() {
    override fun configure() {
        install(TestCatalogsAppModule)
    }
}

@MiskTest(startService = false)
@TagProductArea(ProductArea.BRAND_PORTAL_SEARCH)
internal class IndexedProductTagsStateCalculatorComponentTest {
    @MiskTestModule
    private val module = IndexedProductTagsStateCalculatorComponentTestModule

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var productTagsStateCalculator: IndexedProductTagsStateCalculator

    @Inject
    private lateinit var brandProductTagManager: BrandProductTagManager

    @Inject
    private lateinit var transactor: Transactor

    private lateinit var brand: BrandEvent
    private lateinit var productToken: Token<PRODUCT>

    @BeforeEach
    fun setUp() {
        brand = brandBuilderProvider.get().build()
        productToken = productBuilderProvider.get().setName("Test Product").build(brand).token!!.toToken()
    }

    @Test
    fun `product tags are populated correctly`() {
        with(calculate()) {
            assertThat(token).isEqualTo(productToken.id)
            assertThat(brandProductTags).isEmpty()
        }

        val tagTokens = brandProductTagManager.createBrandProductTag(
            productToken = productToken,
            brandToken = brand.token,
            tagNames = listOf("tag-1", "tag-2"),
        ).map { it.token!! }

        with(calculate()) {
            assertThat(token).isEqualTo(productToken.id)
            assertThat(brandProductTags).containsExactlyInAnyOrderElementsOf(tagTokens)
        }
    }

    @Test
    fun `product tags are deleted accordingly`() {
        val tagTokens = brandProductTagManager.createBrandProductTag(
            productToken = productToken,
            brandToken = brand.token,
            tagNames = listOf("tag-1", "tag-2"),
        ).map { it.token!! }

        with(calculate()) {
            assertThat(token).isEqualTo(productToken.id)
            assertThat(brandProductTags).containsExactlyInAnyOrderElementsOf(tagTokens)
        }

        brandProductTagManager.deleteBrandProductTag(
            productToken = productToken,
            brandProductTagToken = tagTokens[0].toToken(),
        )

        with(calculate()) {
            assertThat(token).isEqualTo(productToken.id)
            assertThat(brandProductTags).containsExactly(tagTokens[1])
        }
    }

    private fun calculate(): ProductTagsUpdateProduct = transactor.callPrimaryReadOnly { session ->
        productTagsStateCalculator.calculate(session, ProductQueries.findByToken(session, productToken))
            as ProductTagsUpdateProduct
    }
}
