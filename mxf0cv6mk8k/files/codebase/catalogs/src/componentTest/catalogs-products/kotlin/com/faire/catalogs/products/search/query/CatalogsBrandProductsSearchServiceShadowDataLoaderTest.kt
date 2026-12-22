package com.faire.catalogs.products.search.query

import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsRealElasticsearchModule
import com.faire.catalogs.products.createProduct
import com.faire.catalogs.products.deleteProduct
import com.faire.catalogs.products.search.CatalogsElasticsearchTestHelper
import com.faire.catalogs.products.search.query.service.CatalogsBrandProductsSearchServiceShadowDataLoader
import com.faire.catalogs.products.service.BrandProductsSearchService
import com.faire.catalogs.products.service.BrandProductsSearchService.GetProductsRequest
import com.faire.catalogs.products.service.BrandProductsSearchService.InternalProductFilters
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.cache.WireAdapter
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.multi_services.FakeShadowReadExecutor
import com.faire.persistence.QueryResultWithTotalCount
import com.faire.product.ProductBuilder
import com.faire.proto.data.Product
import com.faire.proto.data.SearchEligibleProductsRequest
import com.faire.proto.product.BrandProductsFilterRequest
import com.faire.proto.product.GetBrandProductsRequest.SortBy
import com.faire.vendor.elastic.elasticsearch.CoreTestElasticsearchIndexCreationModule
import com.google.inject.Provider
import com.google.inject.util.Modules
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = false)
@TagProductArea(ProductArea.BRAND_PORTAL_SEARCH)
internal class CatalogsBrandProductsSearchServiceShadowDataLoaderTest {
    @MiskTestModule
    private val module = Modules.combine(
        CoreTestElasticsearchIndexCreationModule,
        TestCatalogsRealElasticsearchModule,
    )

    @Inject
    private lateinit var dataLoader: CatalogsBrandProductsSearchServiceShadowDataLoader

    @Inject
    private lateinit var shadowReadExecutor: FakeShadowReadExecutor

    @Inject
    private lateinit var wireAdapter: WireAdapter

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var elasticsearchTestHelper: CatalogsElasticsearchTestHelper

    private lateinit var brandUserTester: BrandUserTester
    private lateinit var brand: BrandEvent

    @BeforeEach
    fun setUp() {
        shadowReadExecutor.resetCounts()
        brand = brandBuilderProvider.get().build()
        brandUserTester = brandUserTesterFactory.signUp(brand)
    }

    @Test
    fun `#getCountsByRequestedState uses ES as source of truth`() {
        val product = productBuilderProvider.get().build(brand)
        elasticsearchTestHelper.indexProducts(listOf(product))

        // delete from DB -> product index should exist in ES
        brandUserTester.deleteProduct(product.token.toString())

        val res = dataLoader.getCountsByRequestedState(
            request = createGetProductRequest(),
        )

        // ES is always used as SOT, so deleted product still appears in index
        assertThat(res[BrandProductsFilterRequest.StateCategory.ACTIVE]?.toInt() ?: -1).isEqualTo(1)
    }

    @Test
    fun `#getProductTaxonomyTypes uses ES as source of truth`() {
        val product = productBuilderProvider.get().build(brand)

        elasticsearchTestHelper.indexProducts(listOf(product))

        val res = dataLoader.getProductTaxonomyTypes(
            request = createGetProductRequest(),
            wireAdapterGenerator = { wireAdapter },
        )

        assertThat(res).hasSize(1)
    }

    @Test
    fun `#queryProducts does not perform shadow reads`() {
        val products = List(4) {
            brandUserTester.createProduct(
                productBuilderProvider.get().setLifecycleState(Product.LifecycleState.UNPUBLISHED)
                    .getDraftProduct(brand.token.id),
            ).product!!
        }

        elasticsearchTestHelper.indexProducts(products)

        dataLoader.queryProducts(createGetProductRequest())

        // Shadow reads are no longer performed
        assertThat(shadowReadExecutor.shadowRead).isEqualTo(0)
    }

    @Test
    fun `#getPaginatedProducts uses ES as source of truth`() {
        val product = productBuilderProvider.get().build(brand)
        elasticsearchTestHelper.indexProducts(listOf(product))

        // Delete from DB, then re-index so ES reflects the deletion (product removed from the index)
        brandUserTester.deleteProduct(product.token.toString())
        elasticsearchTestHelper.indexProducts(listOf(product))

        val result = dataLoader.getPaginatedProducts(brandToken = brand.token)

        // ES path is used (no NotImplementedError); product was removed from ES after re-indexing the deletion
        assertThat(result.results).isEmpty()
        assertThat(result.totalCount).isEqualTo(0)
        assertThat(shadowReadExecutor.shadowRead).isEqualTo(0)
    }

    private fun createGetProductRequest(): GetProductsRequest {
        return GetProductsRequest(
            brandToken = brand.token,
            pageNumber = 1,
            pageSize = 10,
            sortBy = SortBy.A_TO_Z,
            productFilters = InternalProductFilters(),
            overrideLocaleKey = null,
        )
    }

    private fun CatalogsBrandProductsSearchServiceShadowDataLoader.getPaginatedProducts(
        brandToken: Token<BRAND>,
    ): QueryResultWithTotalCount<Product> = getPaginatedProducts(
        brandToken = brandToken,
        pageNumber = 1,
        pageSize = 10,
        query = null,
        prefixMatchSkuOnly = false,
        enableOptionLevelFiltering = false,
        selectabilityFilter = BrandProductsSearchService.ProductSelectabilityFilter.DEFAULT,
        returnUnselectableProducts = false,
        searchFilter = BrandProductsSearchService.ProductSearchFilter.DEFAULT,
        sortBy = SearchEligibleProductsRequest.SortBy.SORT_BY_UNKNOWN,
    )
}
