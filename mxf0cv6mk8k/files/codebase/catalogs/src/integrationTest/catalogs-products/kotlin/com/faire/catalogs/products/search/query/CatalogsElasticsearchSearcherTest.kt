package com.faire.catalogs.products.search.query

import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsRealElasticsearchModule
import com.faire.catalogs.products.createProduct
import com.faire.catalogs.products.search.CatalogsElasticsearchTestHelper
import com.faire.catalogs.products.search.query.service.CatalogsElasticsearchSearcher
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.product.ProductBuilder
import com.faire.proto.data.Product
import com.faire.proto.search.RetrievalIntent
import com.faire.proto.search.RetrievalPurpose
import com.faire.proto.search.RetrievalStrategy
import com.faire.proto.search.RetrievalTarget
import com.faire.test.RunJobs
import com.faire.vendor.elastic.elasticsearch.CoreTestElasticsearchIndexCreationModule
import com.faire.vendor.elastic.elasticsearch.queries.ElasticsearchQueryBuilder
import com.google.inject.Provider
import com.google.inject.util.Modules
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_PORTAL_SEARCH)
internal class CatalogsElasticsearchSearcherTest {
    @MiskTestModule
    private val module = Modules.combine(
        CoreTestElasticsearchIndexCreationModule,
        TestCatalogsRealElasticsearchModule,
    )

    @Inject
    private lateinit var searcher: CatalogsElasticsearchSearcher

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var elasticsearchTestHelper: CatalogsElasticsearchTestHelper

    @Inject
    private lateinit var elasticsearchQueryBuilderFactory: ElasticsearchQueryBuilder.Factory

    private lateinit var brandUserTester: BrandUserTester
    private lateinit var brand: BrandEvent

    private val resultsRetrievalIntent = RetrievalIntent(
        purpose = RetrievalPurpose.PRODUCT_SEARCH,
        strategy = RetrievalStrategy.PRIMARY,
        target = RetrievalTarget.RESULTS,
    )

    @BeforeEach
    fun setup() {
        brand = brandBuilderProvider.get().build()
        brandUserTester = brandUserTesterFactory.signUp(brand)
    }

    @Test
    @RunJobs
    fun `simple query should work`() {
        val products = List(4) {
            brandUserTester.createProduct(
                productBuilderProvider.get().setLifecycleState(Product.LifecycleState.UNPUBLISHED)
                    .getDraftProduct(brand.token.id),
            ).product!!
        }

        elasticsearchTestHelper.indexProducts(products)

        val query = elasticsearchQueryBuilderFactory.create().matchAll()
        val searchRequest = elasticsearchTestHelper.getProductHitsRequest(query)
        val response1ProductTokens = searcher.search(
            searchRequest = searchRequest,
            retrievalIntent = resultsRetrievalIntent,
        ).hits.map { it.id }

        assertThat(response1ProductTokens).containsExactlyElementsOf(products.map { it.token })
    }
}
