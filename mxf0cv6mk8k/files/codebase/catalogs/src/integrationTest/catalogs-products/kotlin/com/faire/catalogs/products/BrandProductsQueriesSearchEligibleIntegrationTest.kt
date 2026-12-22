package com.faire.catalogs.products

import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.products.persistence.queries.BrandProductsQueries
import com.faire.catalogs.products.persistence.queries.BrandProductsQueries.ProductSearchFilter
import com.faire.catalogs.products.persistence.queries.BrandProductsQueries.ProductSelectabilityFilter
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.proto.data.SearchEligibleProductsRequest.PreorderFilter
import com.faire.test.DisableInjectorCache
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_PORTAL_SEARCH)
@DisableInjectorCache
internal class BrandProductsQueriesSearchEligibleIntegrationTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    private lateinit var brand: BrandEvent

    @BeforeEach
    fun setup() {
        brand = brandBuilderProvider.get().build()
        brandUserTesterFactory.signUp(brand)
    }

    @Test
    fun `tokenized name query requires all tokens and excludes products missing a token`() {
        val matchingProduct = productBuilderProvider.get()
            .setName("Nylon Hair Ties | Small | Deluxe")
            .build(brand)
        val missingTokenProduct = productBuilderProvider.get()
            .setName("Nylon Hair Ties")
            .build(brand)

        val resultTokens = transactor.callPrimaryReadOnly { session ->
            BrandProductsQueries.getPaginatedProducts(
                session = session,
                brandToken = brand.token,
                pageNumber = 1,
                pageSize = 10,
                query = "Nylon Hair Ties Small",
                prefixMatchSkuOnly = false,
                selectabilityFilter = ProductSelectabilityFilter(
                    excludeNotForSaleProducts = false,
                    preorderFilter = PreorderFilter.ALL,
                    shippingWindow = null,
                ),
                returnUnselectableProducts = false,
                searchFilter = ProductSearchFilter(
                    excludeOpenSizingProducts = false,
                    excludeCustomizableProducts = false,
                    brandProductTagTokens = listOf(),
                    excludeProductBasedCollectionTokens = listOf(),
                ),
                sortBy = null,
            ).results.map { it.token }
        }

        assertThat(resultTokens).containsExactly(matchingProduct.token!!.toToken())
        assertThat(resultTokens).doesNotContain(missingTokenProduct.token!!.toToken())
    }
}
