package com.faire.catalogs.products

import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.products.settings.CatalogsProductsSetting.ENABLE_EXTERNAL_API_TAXONOMY_TYPE_PREDICTION_261126
import com.faire.catalogs.products.taxonomy_predictor.ProductTaxonomyTypePredictionJob
import com.faire.catalogs.products.taxonomy_predictor.jobs.ExternalApiProductTaxonomyTypePredictionJob
import com.faire.catalogs.proto.CatalogsRPCServiceClient
import com.faire.catalogs.proto.CreateProductRequest
import com.faire.catalogs.taxonomy.fakeTaxonomyType
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.common.Token
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.jobqueue.TestJobPublisher
import com.faire.product.ProductCreationSource
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.Image
import com.faire.proto.data.Product
import com.faire.proto.data.Product.CreatedWith.BRAND_PORTAL_IMPORT_FROM_SHOPIFY
import com.faire.proto.data.Product.CreatedWith.EXTERNAL_API_V2
import com.faire.proto.data.Product.CreatedWith.WEB_BRIDGE_SINGLE_SCRAPE
import com.faire.proto.data.Product.LifecycleState.DRAFT
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductVariationMap
import com.faire.proto.geo.GeoConstraint
import com.faire.proto.iso3166.ISO3166Alpha3
import com.faire.proto.product.BrandProductOptionUpdate
import com.faire.proto.product.BrandProductUpdate
import com.faire.settings.SettingsMutator
import com.faire.taxonomy.ReplicatedTaxonomyTypeTestUtils
import com.faire.test.RunJobs
import com.google.inject.Provider
import com.google.inject.util.Modules
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

// FakeTaxonomyV1Endpoint answers "Hats" for any prompt containing "hat".
private const val HATS_TAXONOMY_TYPE_NAME = "Hats"

@MiskTest(startService = true)
@TagProductArea(ProductArea.TAXONOMY)
internal class ProductManagerTaxonomyPredictionRoutingTest {

    @MiskTestModule
    private val module = Modules.combine(
        TestCatalogsAppModule,
        CatalogsRPCServiceClientTestModule,
    )

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var catalogsRPCServiceClient: CatalogsRPCServiceClient

    @Inject
    private lateinit var taxonomyTypeTestUtils: ReplicatedTaxonomyTypeTestUtils

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    private lateinit var brand: BrandEvent
    private lateinit var hatsTaxonomyTypeToken: Token<TAXONOMY_TYPE>

    @BeforeEach
    fun setUp() {
        brand = brandBuilderProvider.get().build()
        brandUserTesterFactory.signUp(brand)
        taxonomyTypeTestUtils.createTaxonomiesForTest()
        hatsTaxonomyTypeToken = taxonomyTypeTestUtils.createTaxonomyTypeWithName(HATS_TAXONOMY_TYPE_NAME)
    }

    @Test
    @RunJobs
    fun `WEB_BRIDGE_SINGLE_SCRAPE predicts inline rather than enqueueing a prediction job`() {
        val createdProduct = catalogsRPCServiceClient.createProduct(
            product = productWithoutTaxonomyType(),
            source = creationSource(WEB_BRIDGE_SINGLE_SCRAPE),
        )

        assertPublishedPredictionJobCounts(mainQueue = 0, externalApiQueue = 0)
        assertThat(createdProduct.taxonomyType!!.token).isEqualTo(hatsTaxonomyTypeToken.id)
    }

    @Test
    @RunJobs
    fun `an asynchronous source enqueues a prediction job and returns an untyped product`() {
        val createdProduct = catalogsRPCServiceClient.createProduct(
            product = productWithoutTaxonomyType(),
            source = creationSource(BRAND_PORTAL_IMPORT_FROM_SHOPIFY),
        )

        assertPublishedPredictionJobCounts(mainQueue = 1, externalApiQueue = 0)
        assertThat(createdProduct.taxonomyType).isNull()
    }

    @Test
    @RunJobs
    fun `WEB_BRIDGE_SINGLE_SCRAPE keeps a brand-specified taxonomy type instead of predicting`() {
        val brandSpecifiedTaxonomyType = serviceEventFixture.fakeTaxonomyType()

        val createdProduct = catalogsRPCServiceClient.createProduct(
            product = productWithoutTaxonomyType().copy(taxonomyType = brandSpecifiedTaxonomyType),
            source = creationSource(WEB_BRIDGE_SINGLE_SCRAPE),
        )

        assertPublishedPredictionJobCounts(mainQueue = 0, externalApiQueue = 0)
        assertThat(createdProduct.taxonomyType!!.token).isEqualTo(brandSpecifiedTaxonomyType.token)
    }

    @Test
    @RunJobs
    fun `an untyped External API product enqueues an External API prediction job`() {
        val createdProduct = catalogsRPCServiceClient.createProduct(
            product = productWithoutTaxonomyType(),
            source = creationSource(EXTERNAL_API_V2),
        )

        assertPublishedPredictionJobCounts(mainQueue = 0, externalApiQueue = 1)
        with(jobPublisher.takePublishedJobs<ExternalApiProductTaxonomyTypePredictionJob>().single()) {
            assertThat(productToken.id).isEqualTo(createdProduct.token)
            assertThat(brandToken).isEqualTo(brand.token)
            assertThat(source.createdWith).isEqualTo(EXTERNAL_API_V2)
        }
        assertThat(createdProduct.taxonomyType).isNull()
    }

    @Test
    @RunJobs
    fun `an untyped External API product enqueues nothing when External API prediction is off`() {
        settingsMutator.writeSingleValue(ENABLE_EXTERNAL_API_TAXONOMY_TYPE_PREDICTION_261126, false)

        val createdProduct = catalogsRPCServiceClient.createProduct(
            product = productWithoutTaxonomyType(),
            source = creationSource(EXTERNAL_API_V2),
        )

        assertPublishedPredictionJobCounts(mainQueue = 0, externalApiQueue = 0)
        assertThat(createdProduct.taxonomyType).isNull()
    }

    @Test
    @RunJobs
    fun `an External API product keeps a brand-specified taxonomy type instead of predicting`() {
        val brandSpecifiedTaxonomyType = serviceEventFixture.fakeTaxonomyType()

        val createdProduct = catalogsRPCServiceClient.createProduct(
            product = productWithoutTaxonomyType().copy(taxonomyType = brandSpecifiedTaxonomyType),
            source = creationSource(EXTERNAL_API_V2),
        )

        assertPublishedPredictionJobCounts(mainQueue = 0, externalApiQueue = 0)
        assertThat(createdProduct.taxonomyType!!.token).isEqualTo(brandSpecifiedTaxonomyType.token)
    }

    private fun assertPublishedPredictionJobCounts(mainQueue: Int, externalApiQueue: Int) {
        assertThat(jobPublisher.publishedJobsCount<ProductTaxonomyTypePredictionJob>()).isEqualTo(mainQueue)
        assertThat(jobPublisher.publishedJobsCount<ExternalApiProductTaxonomyTypePredictionJob>())
            .isEqualTo(externalApiQueue)
    }

    private fun creationSource(createdWith: Product.CreatedWith): ProductCreationSource {
        return ProductCreationSource(
            createdBy = Product.CreatedBy.BRAND,
            createdByUserToken = null,
            createdWith = createdWith,
        )
    }

    private fun productWithoutTaxonomyType(): BrandProductUpdate {
        return BrandProductUpdate(
            brandToken = brand.token.id,
            name = "Cool hat",
            description = "A hat for cool people",
            variationMap = ProductVariationMap(listOf()),
            images = listOf(Image(url = "https://example.com/hat.jpg")),
            unitMultiplier = 1L,
            minOrderQuantity = 1L,
            lifecycleState = DRAFT,
            options = listOf(
                BrandProductOptionUpdate(
                    variations = listOf(),
                    prices = listOf(
                        ProductOption.Price(
                            wholesalePrice = FaireMoney(50_00L, "USD"),
                            retailPrice = FaireMoney(100_00L, "USD"),
                            geoConstraint = GeoConstraint(country = ISO3166Alpha3.USA),
                        ),
                    ),
                ),
            ),
            taxonomyType = null,
        )
    }
}

private fun CatalogsRPCServiceClient.createProduct(
    product: BrandProductUpdate,
    source: ProductCreationSource,
): Product {
    return CreateProduct().executeBlocking(
        CreateProductRequest(
            product = product,
            source = source.toProto(),
        ),
    ).product!!
}
