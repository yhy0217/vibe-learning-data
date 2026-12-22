package com.faire.catalogs.products.internal

import com.faire.brand.upsertBrandLocalizedData
import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.service.CatalogProductFetcher
import com.faire.catalogs.products.internal.service.ShopIntegrationCreateProductHelper
import com.faire.catalogs.products.taxonomy_predictor.ProductTaxonomyTypePredictionJob
import com.faire.catalogs.proto.InternalCreateProductRequest
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.cache.WireAdapter
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.money.moneyOf
import com.faire.jobqueue.TestJobPublisher
import com.faire.localization.LocaleKey
import com.faire.persistence.Transactor
import com.faire.products.taxonomy_predictor.TaxonomyPredictorLogData
import com.faire.products.taxonomy_predictor.TaxonomyPredictorLogKinesisRecorder
import com.faire.proto.data.Product
import com.faire.proto.data.ProductVariationMap
import com.faire.proto.data.ProductVariationMap.Entry
import com.faire.proto.data.ProductVariationType.COLOR
import com.faire.retailers.internal_service.CreateInternalProduct
import com.faire.retailers.internal_service.CreateInternalProductOption
import com.faire.retailers.internal_service.InternalProductOption
import com.faire.retailers.internal_service.InternalProductOption.Variation
import com.faire.taxonomy.ReplicatedTaxonomyTypeTestUtils
import com.faire.test.RunJobs
import com.faire.vendor.amazon.FakeKinesisFirehoseClient
import com.faire.vendor.amazon.KinesisFirehoseClient.Companion.TAXONOMY_PREDICTOR_LOG
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

// Reflects the dummy taxonomy types the fake LLaVA SageMaker endpoint (FakeTaxonomyV1Endpoint) predicts for.
private const val HATS_TAXONOMY_TYPE_NAME = "Hats"
private const val CANDLE_TAXONOMY_TYPE_NAME = "Candle"

private object ShopIntegrationCreateProductHelperTaxonomySideEffectsTestModule : KAbstractModule() {
    override fun configure() {
        install(TestCatalogsAppModule)
    }
}

/**
 * Covers the taxonomy-type-prediction side effects of [ShopIntegrationCreateProductHelper.createProduct]: whether a
 * prediction job gets published, and what the LLaVA-based prediction pipeline ultimately writes to the product.
 */
@MiskTest(startService = false)
@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_IMPORT)
internal class ShopIntegrationCreateProductHelperTaxonomySideEffectsTest {
    @MiskTestModule
    private val module = ShopIntegrationCreateProductHelperTaxonomySideEffectsTestModule

    @Inject
    private lateinit var helper: ShopIntegrationCreateProductHelper

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var taxonomyTypeTestUtils: ReplicatedTaxonomyTypeTestUtils

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var kinesisFirehoseClient: FakeKinesisFirehoseClient

    @Inject
    private lateinit var kinesisRecorder: TaxonomyPredictorLogKinesisRecorder

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var wireAdapter: WireAdapter

    @Inject
    private lateinit var productFetcher: CatalogProductFetcher

    private lateinit var brand: BrandEvent

    @BeforeEach
    fun setUp() {
        brand = brandBuilderProvider.get().build()
    }

    @Test
    @RunJobs
    fun `does not publish a taxonomy type prediction job when the product already has a taxonomy type`() {
        val hatsTaxonomyTypeToken = taxonomyTypeTestUtils.createTaxonomyTypeWithName(HATS_TAXONOMY_TYPE_NAME)
        val productToCreate = internalProductCreate(
            name = "int_test_product",
            description = "test_description",
            taxonomyTypeToken = hatsTaxonomyTypeToken.id,
        )

        createProduct(productToCreate)

        assertThat(jobPublisher.publishedJobsCount<ProductTaxonomyTypePredictionJob>()).isEqualTo(0)
    }

    @Test
    @RunJobs
    fun `publishes a taxonomy type prediction job when the product is eligible`() {
        val productToCreate = internalProductCreate(name = "int_test_product", description = "test_description")

        createProduct(productToCreate)

        assertThat(jobPublisher.publishedJobsCount<ProductTaxonomyTypePredictionJob>()).isEqualTo(1)
    }

    @Test
    @RunJobs
    fun `applies a taxonomy type prediction from the product name`() {
        taxonomyTypeTestUtils.createTaxonomyTypeWithName(HATS_TAXONOMY_TYPE_NAME)
        val productToCreate = internalProductCreate(name = "Cool hat", description = "Product description")

        val createdProductToken = createProduct(productToCreate).token!!.toToken<PRODUCT>()

        assertThat(fetchProduct(createdProductToken).taxonomyType!!.name).isEqualTo(HATS_TAXONOMY_TYPE_NAME)
    }

    @Test
    @RunJobs
    fun `records the taxonomy type prediction to Kinesis`() {
        taxonomyTypeTestUtils.createTaxonomyTypeWithName(HATS_TAXONOMY_TYPE_NAME)
        kinesisFirehoseClient.reset()
        val productToCreate = internalProductCreate(name = "Cool hat", description = "Product description")

        val createdProductToken = createProduct(productToCreate).token!!.toToken<PRODUCT>()
        kinesisRecorder.flush()

        val records = kinesisFirehoseClient.getRecords(TAXONOMY_PREDICTOR_LOG) as List<TaxonomyPredictorLogData>
        assertThat(records).hasSize(1)
        assertThat(records.single().productToken).isEqualTo(createdProductToken.id)
    }

    @Test
    @RunJobs
    fun `applies a taxonomy type prediction from the product description`() {
        taxonomyTypeTestUtils.createTaxonomyTypeWithName(CANDLE_TAXONOMY_TYPE_NAME)
        val productToCreate = internalProductCreate(name = "My new product", description = "This is a candle")

        val createdProductToken = createProduct(productToCreate).token!!.toToken<PRODUCT>()

        assertThat(fetchProduct(createdProductToken).taxonomyType!!.name).isEqualTo(CANDLE_TAXONOMY_TYPE_NAME)
    }

    @Test
    @RunJobs
    fun `applies a taxonomy type prediction from the brand description`() {
        taxonomyTypeTestUtils.createTaxonomyTypeWithName(CANDLE_TAXONOMY_TYPE_NAME)
        serviceEventFixture.upsertBrandLocalizedData(
            brandToken = brand.token,
            localeKey = LocaleKey.ENGLISH,
            description = "We sell candles",
        )
        val productToCreate = internalProductCreate(
            name = "Here's some new product",
            description = "Description without taxonomy hints",
        )

        val createdProductToken = createProduct(productToCreate).token!!.toToken<PRODUCT>()

        assertThat(fetchProduct(createdProductToken).taxonomyType).isNotNull()
    }

    @Test
    @RunJobs
    fun `falls back to a subsequent taxonomy type when the first prediction is ambiguous`() {
        taxonomyTypeTestUtils.createTaxonomyTypeWithName(HATS_TAXONOMY_TYPE_NAME)
        val productToCreate = internalProductCreate(
            name = "New product with ambiguous taxonomy",
            description = "Description without taxonomy hints",
        )

        val createdProductToken = createProduct(productToCreate).token!!.toToken<PRODUCT>()

        assertThat(fetchProduct(createdProductToken).taxonomyType!!.name).isEqualTo(HATS_TAXONOMY_TYPE_NAME)
    }

    @Test
    @RunJobs
    fun `does not set a taxonomy type when every prediction is invalid`() {
        val productToCreate = internalProductCreate(
            name = "Name without taxonomy hints",
            description = "Description without taxonomy hints",
        )

        val createdProductToken = createProduct(productToCreate).token!!.toToken<PRODUCT>()

        assertThat(fetchProduct(createdProductToken).taxonomyType).isNull()
    }

    private fun createProduct(product: CreateInternalProduct) = helper.createProduct(
        InternalCreateProductRequest(brandToken = brand.token.id, product = product),
    ).product!!

    private fun fetchProduct(productToken: Token<PRODUCT>): Product {
        return transactor.callPrimaryReadOnly { session ->
            wireAdapter.toWire(productFetcher.findByToken(session, productToken))
        }
    }

    private fun internalProductCreate(
        name: String,
        description: String,
        taxonomyTypeToken: String? = null,
    ): CreateInternalProduct {
        return CreateInternalProduct(
            idempotenceToken = "product_idempotence_token",
            name = name,
            description = description,
            lifecycleState = Product.LifecycleState.DRAFT,
            unitMultiplier = 1,
            minOrderQuantity = 1,
            variationMap = ProductVariationMap(listOf(Entry("color", listOf("red"), COLOR))),
            options = listOf(
                CreateInternalProductOption(
                    idempotenceToken = "option_idempotence_token",
                    variations = listOf(Variation("color", "red")),
                    sku = "o1",
                    lifecycleState = Product.LifecycleState.PUBLISHED,
                    prices = listOf(
                        InternalProductOption.Price(
                            wholesalePrice = moneyOf(10L, currencyCode = "USD"),
                            retailPrice = moneyOf(20L, currencyCode = "USD"),
                        ),
                    ),
                ),
            ),
            taxonomyTypeToken = taxonomyTypeToken,
        )
    }
}
