package com.faire.catalogs.products

import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.products.search.TestCatalogsRealElasticsearchWithRealIndexerModule
import com.faire.catalogs.products.search.metrics.CatalogsBrandProductSearchShadowComparisonMetric
import com.faire.catalogs.products.search.metrics.ShadowComparisonOperation
import com.faire.catalogs.products.search.metrics.ShadowComparisonResult
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.observability.metrics.test.TestMetricsModule
import com.faire.product.ProductBuilder
import com.faire.vendor.elastic.elasticsearch.CoreTestElasticsearchIndexCreationModule
import com.google.inject.Provider
import com.google.inject.util.Modules
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

/**
 * End-to-end parity check for Stage 1 (shadow) of the create-path indexing rework: creating a product through
 * the full ProductManager path must produce a new-pipeline document that matches the calculator document,
 * recorded as a MATCH on [CatalogsBrandProductSearchShadowComparisonMetric].
 *
 * The product is created with multiple options so the comparator's option-order normalization is exercised
 * end-to-end and both augmenters run across a multi-option product. Non-default augmenter outputs are not
 * reachable on the create path — fulfillment-strategy rows are written only by the update RPC / backfill, and
 * the bestseller badge is DS-driven and keyed by a token that only exists post-create — so a create always
 * augments at the defaults (FULFILLED_BY_BRAND, not-bestseller). Those non-default paths are covered by the
 * augmenter component tests and by the update-path shadow (BRA4-338).
 *
 * The comparison runs inline (sample percentage defaults to 100 in tests); [TestMetricsModule] reads the
 * recorded result.
 */
@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCTS_API)
internal class CatalogsProductShadowIndexComparisonTest {
    @MiskTestModule
    private val module = Modules.combine(
        CoreTestElasticsearchIndexCreationModule,
        TestMetricsModule,
        Modules.override(TestCatalogsAppModule).with(TestCatalogsRealElasticsearchWithRealIndexerModule),
    )

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    private lateinit var brandUser: BrandUserTester
    private lateinit var brand: BrandEvent

    @BeforeEach
    fun setUp() {
        brand = brandBuilderProvider.get().build()
        brandUser = brandUserTesterFactory.signUp(brand)
    }

    @Test
    fun `new pipeline document matches calculator document on multi-option product creation`() {
        brandUser.createProduct(
            product = productBuilderProvider.get()
                .addVariations("size", "Small", "Large")
                .getDraftProduct(brand.token.id),
        ).product!!

        assertThatMetric(CatalogsBrandProductSearchShadowComparisonMetric)
            .withLabels(
                CatalogsBrandProductSearchShadowComparisonMetric.Labels.OPERATION
                    withValue ShadowComparisonOperation.CREATE,
                CatalogsBrandProductSearchShadowComparisonMetric.Labels.RESULT
                    withValue ShadowComparisonResult.MATCH,
            )
            .recordedAtLeastOneMetric()
    }
}
