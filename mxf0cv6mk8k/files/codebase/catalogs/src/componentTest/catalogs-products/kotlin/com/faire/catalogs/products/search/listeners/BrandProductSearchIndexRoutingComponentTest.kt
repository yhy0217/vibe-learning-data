package com.faire.catalogs.products.search.listeners

import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.product_listing_quality.createProductListingQualityMetrics
import com.faire.catalogs.products.search.indexer.FakeBrandProductSearchIndexWork
import com.faire.catalogs.products.search.indexer.IndexUpdateRequest
import com.faire.catalogs.products.search.indexer.IndexUpdateRequest.UpdateScope
import com.faire.catalogs.products.search.indexer.service.BrandProductSearchIndexWorkOrigin
import com.faire.catalogs.products.updateProduct
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.catalogs.test_scenario.CatalogsBrandProductAdminTestScenario
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.product.BrandFacingProductSearchSettings.ENABLED_BRAND_FACING_PRODUCT_SEARCH_SYNC_SOURCES
import com.faire.product.ProductBuilder
import com.faire.product.ProductCreationSource
import com.faire.product_listing_quality.ProductListingQualityMetricsEvent.ListingQualityIssue
import com.faire.proto.data.Product
import com.faire.proto.data.ProductListingQualityIssueType.LOW_IMAGE_RESOLUTION
import com.faire.proto.data.ProductVariation
import com.faire.proto.data.ProductVariationMap
import com.faire.proto.products.search_index.BrandProductSearchIndexRefresh
import com.faire.scenario.TestScenarioRunner
import com.faire.settings.SettingsMutator
import com.faire.test.RunJobs
import com.google.inject.Module
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = false)
@TagProductArea(ProductArea.BRAND_PORTAL_SEARCH)
internal class BrandProductSearchIndexRoutingComponentTest {
    @MiskTestModule
    private val module = moduleWithRecordedWork()

    @Inject
    private lateinit var brandProductSearchIndexWork: FakeBrandProductSearchIndexWork

    @Inject
    private lateinit var testScenarioFactory: CatalogsBrandProductAdminTestScenario.Factory

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    private lateinit var brand: BrandEvent
    private lateinit var product: Product
    private lateinit var productToken: Token<PRODUCT>
    private lateinit var brandUserTester: BrandUserTester

    @BeforeEach
    fun setUp() {
        val testScenario = testScenarioRunner.setup(testScenarioFactory)
        brand = testScenario.brand
        brandUserTester = testScenario.brandUserTester
        product = testScenario.product
        productToken = product.token!!.toToken()

        brandProductSearchIndexWork.reset()
    }

    @RunJobs
    @Test
    fun `creating a product records a FULL refresh tagged as a create`() {
        val createdToken = productBuilderProvider.get().build(brand).token!!.toToken<PRODUCT>()

        assertThat(brandProductSearchIndexWork.refreshesFor(createdToken)).containsExactly(fullRefresh(createdToken))
        assertThat(brandProductSearchIndexWork.originsFor(createdToken))
            .containsExactly(BrandProductSearchIndexWorkOrigin.PRODUCT_CREATE)
    }

    @RunJobs
    @Test
    fun `creating a product from a synchronous source records no post-transaction work`() {
        // A synchronous source indexes in-request (ProductWriteService), so the create must not also record
        // post-transaction work — that would double-index. Work is only the sync refresh's post-commit fallback,
        // so nothing is recorded on the happy path.
        productBuilderProvider.get()
            .setCreationSource(synchronousSource())
            .build(brand)

        assertThat(brandProductSearchIndexWork.refreshedProducts()).isEmpty()
    }

    @RunJobs
    @Test
    fun `updating a product records one FULL refresh`() {
        clearSynchronousSources()

        // Adding a variation touches the product and its option rows in one transaction, so the listener sees several
        // changed rows for the product but records a single refresh.
        brandUserTester.updateProduct(
            product = product.copy(
                name = "Updated Product",
                variationMap = ProductVariationMap(listOf(ProductVariationMap.Entry("color", listOf("red")))),
                options = listOf(
                    product.options.single().copy(variations = listOf(ProductVariation("color", "red"))),
                ),
            ),
        )

        assertThat(brandProductSearchIndexWork.refreshesFor(productToken)).containsExactly(fullRefresh(productToken))
        assertThat(brandProductSearchIndexWork.originsFor(productToken))
            .containsExactly(BrandProductSearchIndexWorkOrigin.PRODUCT_UPDATE)
    }

    @RunJobs
    @Test
    fun `updating a product from a synchronous source records no post-transaction work`() {
        brandUserTester.updateProduct(product = product.copy(name = "Updated Product"))

        assertThat(brandProductSearchIndexWork.refreshedProducts()).isEmpty()
    }

    @RunJobs
    @Test
    fun `writes outside the product services record post-transaction work`() {
        // Listing-quality issues are written by an event consumer, not ProductManager, so this covers the writers
        // that never go through the product write services.
        serviceEventFixture.createProductListingQualityMetrics(
            productToken = productToken,
            issues = listOf(
                ListingQualityIssue(type = LOW_IMAGE_RESOLUTION, active = true),
            ),
        )

        // The consumer may write in more than one transaction, and each records its own refresh.
        assertThat(brandProductSearchIndexWork.refreshesFor(productToken)).containsOnly(fullRefresh(productToken))
        assertThat(brandProductSearchIndexWork.originsFor(productToken))
            .containsOnly(BrandProductSearchIndexWorkOrigin.PRODUCT_UPDATE)
    }

    private fun synchronousSource(): ProductCreationSource =
        ProductCreationSource(
            createdBy = null,
            createdByUserToken = null,
            createdWith = Product.CreatedWith.BRAND_PORTAL_SINGLE_PRODUCT,
        )

    private fun clearSynchronousSources() {
        // Brand-portal updates default to a synchronous source, which indexes in-request and stands the listener
        // down; clearing the sync sources keeps the update on the async listener these update assertions target.
        settingsMutator.writeSingleValue(ENABLED_BRAND_FACING_PRODUCT_SEARCH_SYNC_SOURCES, listOf())
    }

    private fun fullRefresh(productToken: Token<PRODUCT>): BrandProductSearchIndexRefresh =
        IndexUpdateRequest.of(
            productToken = productToken,
            eventTimestampMillis = clock.currentTimeMillis(),
            UpdateScope.FULL,
        ).toBrandProductSearchIndexRefresh()
}

private fun moduleWithRecordedWork(): Module {
    return FakeBrandProductSearchIndexWork.overriding(TestCatalogsAppModule)
}
