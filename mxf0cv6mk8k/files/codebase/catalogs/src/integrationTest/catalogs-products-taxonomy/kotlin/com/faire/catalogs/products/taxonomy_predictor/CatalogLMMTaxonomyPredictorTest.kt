package com.faire.catalogs.products.taxonomy_predictor

import com.faire.brand.createBrand
import com.faire.brand.upsertBrandLocalizedData
import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.client.events.taxonomy_prediction.TaxonomyPredictionReviewRequestEvent
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.products.createProduct
import com.faire.catalogs.products.getProduct
import com.faire.catalogs.products.settings.CatalogsProductsSetting.ENABLE_EXTERNAL_API_TAXONOMY_TYPE_PREDICTION_261126
import com.faire.catalogs.products.taxonomy_predictor.jobs.ExternalApiProductTaxonomyTypePredictionJob
import com.faire.catalogs.products.taxonomy_predictor.service.ApplyPredictionResult
import com.faire.catalogs.products.taxonomy_predictor.service.CatalogsProductTaxonomyTypePredictorDataLoader
import com.faire.catalogs.products.taxonomy_predictor.service.ProductTaxonomyTypeUpdater
import com.faire.catalogs.products.updateProduct
import com.faire.catalogs.taxonomy.createTaxonomyType
import com.faire.catalogs.taxonomy.predictTaxonomy
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.catalogs.test.brands.allProducts
import com.faire.catalogs.test.users.AbstractUserTester
import com.faire.catalogs.test.users.AdminUserTester
import com.faire.catalogs.test.users.RetailerUserTester
import com.faire.catalogs.test_scenario.CatalogsBrandAndRetailerAndAdminTestScenario
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.USER
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.machine_learning.sagemaker.ModularFakeSagemakerModel
import com.faire.core.protos.toBrandProductUpdate
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.core.time.TestClock
import com.faire.events.EventRecord
import com.faire.events.EventSchemaTester
import com.faire.events.TestEventRecorder
import com.faire.jobqueue.TestJobPublisher
import com.faire.localization.LocaleKey
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.product.ProductCreationSource
import com.faire.products.taxonomy_predictor.TaxonomyTypePredictionProduct
import com.faire.proto.admin.PredictTaxonomyRequest
import com.faire.proto.data.Image
import com.faire.proto.data.Product
import com.faire.proto.data.ProductFeedbackData
import com.faire.proto.data.TaxonomyType
import com.faire.proto.event.EventSchema
import com.faire.scenario.TestScenarioRunner
import com.faire.settings.Settings
import com.faire.settings.SettingsMutator
import com.faire.taxonomy.ReviewRateAndLimit
import com.faire.taxonomy.TaxonomyTypeTaggingSetting.LLAVA_PREDICTION_BATCHED_ENDPOINT_NAME
import com.faire.taxonomy.TaxonomyTypeTaggingSetting.TAXONOMY_LMM_PREDICTION_ADMIN_REVIEW_CONFIG
import com.faire.test.RunJobs
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.time.Duration
import java.util.concurrent.TimeUnit

private const val HATS_TAXONOMY_TYPE_NAME = "Hats"
private const val CANDLE_TAXONOMY_TYPE_NAME = "Candle"
private const val HAT_PRODUCT_NAME = "Ugly hat"
private const val CANDLE_PRODUCT_DESCRIPTION = "Scented candle"

@MiskTest(startService = true)
@TagProductArea(ProductArea.TAXONOMY)
internal class CatalogLMMTaxonomyPredictorTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var sagemakerModel: ModularFakeSagemakerModel

    @Inject
    private lateinit var eventSchemaTester: EventSchemaTester

    @Inject
    private lateinit var eventRecorder: TestEventRecorder

    @Inject
    private lateinit var settings: Settings

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var catalogsProductTaxonomyTypePredictorDataLoader: CatalogsProductTaxonomyTypePredictorDataLoader

    @Inject
    private lateinit var productTaxonomyTypeUpdater: ProductTaxonomyTypeUpdater

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    private lateinit var catalogsTestScenarioFactory: CatalogsBrandAndRetailerAndAdminTestScenario.Factory

    private lateinit var adminUser: AdminUserTester
    private lateinit var retailerUser: RetailerUserTester
    private lateinit var brandUser: BrandUserTester
    private lateinit var brand: BrandEvent
    private lateinit var hatsTaxonomyTypeToken: String
    private lateinit var candlesTaxonomyTypeToken: String
    private lateinit var newEndpointTaxonomyTypeToken: String

    @BeforeEach
    fun setUp() {
        val testScenario = testScenarioRunner.setup(catalogsTestScenarioFactory)
        brand = testScenario.brand
        adminUser = testScenario.adminUserTester
        retailerUser = testScenario.retailerUserTester
        brandUser = testScenario.brandUserTester

        hatsTaxonomyTypeToken = adminUser.createTaxonomyType(HATS_TAXONOMY_TYPE_NAME).token!!
        candlesTaxonomyTypeToken = adminUser.createTaxonomyType(CANDLE_TAXONOMY_TYPE_NAME).token!!
        newEndpointTaxonomyTypeToken = adminUser.createTaxonomyType("V2 Test").token!!

        eventSchemaTester.createEventSchemaDynamoTable()
        eventSchemaTester.createEventSchema(
            eventKey = "admin-brand_predict_taxonomy-click",
            productArea = ProductArea.ADMIN.name,
            name = "admin predict taxonomy click",
            action = EventSchema.Action.CLICK,
            parameters = listOf(),
        )
    }

    @Test
    @RunJobs
    fun `will run taxonomy prediction for product created by Faire Admin`() {
        val productToken = productBuilderProvider.get()
            .setName(HAT_PRODUCT_NAME)
            .build(brand)
            .token!!

        jobPublisher.publish(
            ProductTaxonomyTypePredictionJob(
                productToken = productToken.toToken(),
                source = ProductCreationSource(
                    createdBy = Product.CreatedBy.FAIRE,
                    createdWith = Product.CreatedWith.ADMIN_BULK_IMPORT_CSV,
                    createdByUserToken = adminUser.userToken(),
                ),
            ),
        )

        val brandProduct = brandUser.getProduct(productToken)
        assertThat(brandProduct.taxonomyType!!.token).isEqualTo(hatsTaxonomyTypeToken)
    }

    @Test
    @RunJobs
    fun `will run taxonomy prediction for product created by BPO`() {
        val productToken = productBuilderProvider.get()
            .setName(HAT_PRODUCT_NAME)
            .build(brand)
            .token!!

        jobPublisher.publish(
            ProductTaxonomyTypePredictionJob(
                productToken = productToken.toToken(),
                source = ProductCreationSource(
                    createdBy = Product.CreatedBy.BPO,
                    createdWith = Product.CreatedWith.ADMIN_BULK_IMPORT_CSV,
                    createdByUserToken = adminUser.userToken(),
                ),
            ),
        )

        val brandProduct = brandUser.getProduct(productToken)
        assertThat(brandProduct.taxonomyType!!.token).isEqualTo(hatsTaxonomyTypeToken)
    }

    @Test
    @RunJobs
    fun `prediction triggers a taxonomy review`() {
        val productToken = productBuilderProvider.get()
            .setName(HAT_PRODUCT_NAME)
            .build(brand)
            .token!!
            .toToken<PRODUCT>()

        jobPublisher.publish(
            ProductTaxonomyTypePredictionJob(
                productToken = productToken,
                source = ProductCreationSource(
                    createdBy = Product.CreatedBy.FAIRE,
                    createdWith = Product.CreatedWith.ADMIN_BULK_IMPORT_CSV,
                    createdByUserToken = adminUser.userToken(),
                ),
            ),
        )

        with(eventBus.takeEvents<TaxonomyPredictionReviewRequestEvent>().single()) {
            assertThat(productToken).isEqualTo(productToken)
            assertThat(taxonomyTypeToken!!.id).isEqualTo(hatsTaxonomyTypeToken)
            assertThat(source).isEqualTo(ProductFeedbackData.Source.LLAVA_PREDICTION)
        }
    }

    @Test
    @RunJobs
    fun `repeat prediction won't create additional reviews`() {
        val product = productBuilderProvider.get()
            .setName(HAT_PRODUCT_NAME)
            .build(brand)

        val productToken = product.token!!.toToken<PRODUCT>()

        jobPublisher.publish(
            ProductTaxonomyTypePredictionJob(
                productToken = productToken,
                source = ProductCreationSource(
                    createdBy = Product.CreatedBy.FAIRE,
                    createdWith = Product.CreatedWith.ADMIN_BULK_IMPORT_CSV,
                    createdByUserToken = adminUser.userToken(),
                ),
            ),
        )

        assertNumberOfPendingFeedbacks(productToken = productToken, expectedCount = 1)

        brandUser.updateProduct(
            product.toBrandProductUpdate().copy(
                name = "Alt name",
                description = "candle holder",
            ),
        )

        jobPublisher.publish(
            ProductTaxonomyTypePredictionJob(
                productToken = productToken,
                source = ProductCreationSource(
                    createdBy = Product.CreatedBy.FAIRE,
                    createdWith = Product.CreatedWith.SINGLE_PRODUCT_EDITOR,
                    createdByUserToken = adminUser.userToken(),
                ),
            ),
        )
        assertNumberOfPendingFeedbacks(productToken = productToken, expectedCount = 1)
    }

    @Test
    @RunJobs
    fun `won't create reviews with review rate at zero`() {
        settingsMutator.writeSingleValue(
            TAXONOMY_LMM_PREDICTION_ADMIN_REVIEW_CONFIG,
            ReviewRateAndLimit(
                reviewRateBps = 0L,
                maxPerBrandAndType = 20L,
            ),
        )
        val product = productBuilderProvider.get()
            .setName(HAT_PRODUCT_NAME)
            .build(brand)

        val productToken = product.token!!.toToken<PRODUCT>()

        jobPublisher.publish(
            ProductTaxonomyTypePredictionJob(
                productToken = productToken,
                source = ProductCreationSource(
                    createdBy = Product.CreatedBy.FAIRE,
                    createdWith = Product.CreatedWith.ADMIN_BULK_IMPORT_CSV,
                    createdByUserToken = adminUser.userToken(),
                ),
            ),
        )

        assertNumberOfPendingFeedbacks(productToken = productToken, expectedCount = 0)
    }

    @Test
    @RunJobs
    fun `does not retry SageMaker on OOM exception`() {
        val product = productBuilderProvider.get()
            .setName(HAT_PRODUCT_NAME)
            .setDescription("out_of_memory triggering description")
            .build(brand)

        nullifyTaxonomyType(product.token!!.toToken())

        val productToken = product.token!!.toToken<PRODUCT>()

        assertThat(jobPublisher.delayedJobsInQueueCount<ProductTaxonomyTypePredictionJob>()).isEqualTo(0)

        jobPublisher.publish(
            ProductTaxonomyTypePredictionJob(
                productToken = productToken,
                source = ProductCreationSource(
                    createdBy = Product.CreatedBy.BRAND,
                    createdWith = Product.CreatedWith.BRAND_PORTAL_IMPORT_FROM_SHOPIFY,
                    createdByUserToken = brandUser.userToken(),
                ),
            ),
        )

        assertDelayedPredictionJobCountAndProcess(expectedJobCount = 0)

        val savedProduct = brandUser.getProduct(productToken)
        assertThat(savedProduct.taxonomyType).isNull()

        assertThat(sagemakerModel.endpointCallCount).isEqualTo(
            mapOf(settings.get(LLAVA_PREDICTION_BATCHED_ENDPOINT_NAME) to 1),
        )
    }

    @Test
    @RunJobs
    fun `can switch over to a different sagemaker endpoint with setting value`() {
        val productToken = productBuilderProvider.get()
            .setName("v2 taxonomy type product")
            .build(brand)
            .token!!

        nullifyTaxonomyType(productToken.toToken())

        jobPublisher.publish(
            ProductTaxonomyTypePredictionJob(
                productToken = productToken.toToken(),
                source = ProductCreationSource(
                    createdBy = Product.CreatedBy.FAIRE,
                    createdWith = Product.CreatedWith.ADMIN_BULK_IMPORT_CSV,
                    createdByUserToken = adminUser.userToken(),
                ),
            ),
        )

        assertThat(brandUser.getProduct(productToken).taxonomyType).isNull()

        settingsMutator.writeSingleValue(LLAVA_PREDICTION_BATCHED_ENDPOINT_NAME, "llava-product-taxonomy-v2")

        jobPublisher.publish(
            ProductTaxonomyTypePredictionJob(
                productToken = productToken.toToken(),
                source = ProductCreationSource(
                    createdBy = Product.CreatedBy.FAIRE,
                    createdWith = Product.CreatedWith.ADMIN_BULK_IMPORT_CSV,
                    createdByUserToken = adminUser.userToken(),
                ),
            ),
        )

        val brandProduct = brandUser.getProduct(productToken)
        assertThat(brandProduct.taxonomyType!!.token).isEqualTo(newEndpointTaxonomyTypeToken)
        assertThat(sagemakerModel.endpointCallCount["llava-product-taxonomy-v2"]).isEqualTo(1)

        // v1 endpoint will have 2 calls because it returns an invalid taxonomy type for "v2 taxonomy type product".
        assertThat(sagemakerModel.endpointCallCount["llava-product-taxonomy-batched-v1"]).isEqualTo(2)
    }

    @Test
    @RunJobs
    fun `External API prediction job applies the predicted taxonomy type to an untyped product`() {
        val productToken = productBuilderProvider.get()
            .setName(HAT_PRODUCT_NAME)
            .build(brand)
            .token!!
            .toToken<PRODUCT>()
        nullifyTaxonomyType(productToken)

        jobPublisher.publish(externalApiPredictionJob(productToken))

        assertThat(brandUser.getProduct(productToken).taxonomyType!!.token).isEqualTo(hatsTaxonomyTypeToken)
        with(eventBus.takeEvents<TaxonomyPredictionReviewRequestEvent>().single()) {
            assertThat(taxonomyTypeToken!!.id).isEqualTo(hatsTaxonomyTypeToken)
            assertThat(source).isEqualTo(ProductFeedbackData.Source.LLAVA_PREDICTION)
        }
    }

    @Test
    @RunJobs
    fun `External API prediction job keeps a brand-set taxonomy type`() {
        val product = productBuilderProvider.get()
            .setName(HAT_PRODUCT_NAME)
            .build(brand)
        val productToken = product.token!!.toToken<PRODUCT>()
        val brandSetTaxonomyTypeToken = brandUser.getProduct(productToken).taxonomyType!!.token

        jobPublisher.publish(externalApiPredictionJob(productToken))

        assertThat(brandSetTaxonomyTypeToken).isNotEqualTo(hatsTaxonomyTypeToken)
        assertThat(brandUser.getProduct(productToken).taxonomyType!!.token).isEqualTo(brandSetTaxonomyTypeToken)
        assertNumberOfPendingFeedbacks(productToken = productToken, expectedCount = 0)
        assertThat(sagemakerModel.endpointCallCount).isEmpty()
    }

    @Test
    @RunJobs
    fun `External API prediction job skips queued products when External API prediction is off`() {
        val productToken = productBuilderProvider.get()
            .setName(HAT_PRODUCT_NAME)
            .build(brand)
            .token!!
            .toToken<PRODUCT>()
        nullifyTaxonomyType(productToken)
        settingsMutator.writeSingleValue(ENABLE_EXTERNAL_API_TAXONOMY_TYPE_PREDICTION_261126, false)

        jobPublisher.publish(externalApiPredictionJob(productToken))

        assertThat(brandUser.getProduct(productToken).taxonomyType).isNull()
        assertNumberOfPendingFeedbacks(productToken = productToken, expectedCount = 0)
        assertThat(sagemakerModel.endpointCallCount).isEmpty()
    }

    @Test
    @RunJobs
    fun `skips the write and the review when the stored type changed during prediction`() {
        val product = productBuilderProvider.get()
            .setName(HAT_PRODUCT_NAME)
            .build(brand)
        val productToken = product.token!!.toToken<PRODUCT>()
        nullifyTaxonomyType(productToken)

        val result = actionScopedRequestInformationProvider.enteringActionScope {
            productTaxonomyTypeUpdater.applyPredictedTaxonomyType(
                product = TaxonomyTypePredictionProduct(
                    token = productToken,
                    name = HAT_PRODUCT_NAME,
                    description = null,
                    taxonomyType = TaxonomyType(token = candlesTaxonomyTypeToken),
                    hasUserDefinedTaxonomyType = false,
                    brandToken = brand.token,
                    imageUrl = null,
                ),
                productCreationSource = ProductCreationSource(
                    createdBy = Product.CreatedBy.FAIRE,
                    createdWith = Product.CreatedWith.ADMIN_BULK_IMPORT_CSV,
                    createdByUserToken = adminUser.userToken(),
                ),
            )
        }

        assertThat(result).isEqualTo(ApplyPredictionResult.NOT_APPLIED)
        assertThat(brandUser.getProduct(productToken).taxonomyType).isNull()
        assertNumberOfPendingFeedbacks(productToken = productToken, expectedCount = 0)
    }

    @RunJobs
    @Test
    fun `taxonomy predictor data loader prefers the english description`() {
        val brand = serviceEventFixture.createBrand()
        serviceEventFixture.upsertBrandLocalizedData(
            brandToken = brand.token,
            localeKey = LocaleKey.FRENCH,
            description = "French description",
        )
        serviceEventFixture.upsertBrandLocalizedData(
            brandToken = brand.token,
            localeKey = LocaleKey.SPANISH,
            description = "Spanish description",
        )
        serviceEventFixture.upsertBrandLocalizedData(
            brandToken = brand.token,
            localeKey = LocaleKey.ENGLISH,
            description = "English description",
        )

        val brandData = catalogsProductTaxonomyTypePredictorDataLoader.getEnglishBrandData(brand.token)
        assertThat(brandData.description).isEqualTo("English description")
    }

    @RunJobs
    @Test
    fun `predictTaxonomy applies to products created with SPE`() {
        brandUser.createProduct(
            productBuilderProvider.get().getDraftProduct(brand.token.id).toBrandProductUpdate().copy(
                name = HAT_PRODUCT_NAME,
                description = "Ugly hat",
                lifecycleState = Product.LifecycleState.PUBLISHED,
                taxonomyType = TaxonomyType(token = candlesTaxonomyTypeToken),
            ),
        )

        val product = brandUser.allProducts.single { it.name == HAT_PRODUCT_NAME }
        assertThat(product.taxonomyType!!.token).isEqualTo(candlesTaxonomyTypeToken)

        val result = adminUser.predictTaxonomy(brandUser.getBrandToken())

        with(taxonomyPredictionPeteEvents().single()) {
            assertThat(brandToken).isEqualTo(brandUser.getBrandToken().id)
        }
        assertThat(result.numProductsUpdated).isEqualTo(1)
        assertDelayedPredictionJobCountAndProcess(1)

        with(brandUser.allProducts.single { it.name == HAT_PRODUCT_NAME }) {
            assertThat(taxonomyType!!.token).isEqualTo(hatsTaxonomyTypeToken)
        }

        assertNumberOfPendingFeedbacks(productToken = product.token!!.toToken(), expectedCount = 1)
    }

    @RunJobs
    @Test
    fun `BPO re-predicts only recently updated products`() {
        brandUser.createProduct(
            productBuilderProvider.get().getDraftProduct(brand.token.id).toBrandProductUpdate().copy(
                name = HAT_PRODUCT_NAME,
                description = "Ugly hat",
                lifecycleState = Product.LifecycleState.DRAFT,
                taxonomyType = null,
            ),
        )

        brandUser.createProduct(
            productBuilderProvider.get().getDraftProduct(brand.token.id).toBrandProductUpdate().copy(
                name = "Scented wax",
                description = CANDLE_PRODUCT_DESCRIPTION,
                lifecycleState = Product.LifecycleState.DRAFT,
                taxonomyType = null,
            ),
        )

        clock.advance(1, TimeUnit.DAYS)

        val hatProduct = brandUser.allProducts.single { it.name == HAT_PRODUCT_NAME }
        adminUser.updateProduct(
            hatProduct.toBrandProductUpdate().copy(
                taxonomyType = TaxonomyType(token = candlesTaxonomyTypeToken),
                images = listOf(
                    Image(url = "https://fake.com/hat.jpg"),
                ),
                lifecycleState = Product.LifecycleState.PUBLISHED,
            ),
        )

        val result = adminUser.predictTaxonomy(
            brandToken = brandUser.getBrandToken(),
            request = PredictTaxonomyRequest(
                updateWindowHours = 1,
            ),
        )

        with(taxonomyPredictionPeteEvents().single()) {
            assertThat(brandToken).isEqualTo(brandUser.getBrandToken().id)
        }
        assertThat(result.numProductsUpdated).isEqualTo(1)
        assertDelayedPredictionJobCountAndProcess(1)

        with(brandUser.allProducts.single { it.name == HAT_PRODUCT_NAME }) {
            assertThat(taxonomyType!!.token).isEqualTo(hatsTaxonomyTypeToken)
        }
    }

    private fun nullifyTaxonomyType(productToken: Token<PRODUCT>) {
        transactor.callPrimary { session ->
            val dbProduct = ProductQueries.findByToken(session, productToken)
            dbProduct.updateTaxonomyTypeAndNonReturnableReason(
                session = session,
                dbTaxonomyType = null,
                nonReturnableReason = null,
                nonResellableReason = null,
            )
        }
    }

    private fun externalApiPredictionJob(productToken: Token<PRODUCT>): ExternalApiProductTaxonomyTypePredictionJob {
        return ExternalApiProductTaxonomyTypePredictionJob(
            productToken = productToken,
            brandToken = brand.token,
            source = ProductCreationSource(
                createdBy = Product.CreatedBy.BRAND,
                createdWith = Product.CreatedWith.EXTERNAL_API_V2,
                createdByUserToken = brandUser.userToken(),
            ),
        )
    }

    private fun assertDelayedPredictionJobCountAndProcess(expectedJobCount: Int) {
        val jobCount = jobPublisher.delayedJobsInQueueCount<ProductTaxonomyTypePredictionJob>()
        assertThat(jobCount).isEqualTo(expectedJobCount)
        // max configured delay is 20
        clock.advance(Duration.ofMinutes(30))
        jobPublisher.processDelayedJobs()
    }

    private fun assertNumberOfPendingFeedbacks(productToken: Token<PRODUCT>, expectedCount: Long) {
        assertThat(eventBus.takeEvents<TaxonomyPredictionReviewRequestEvent>().filter { it.productToken == productToken })
            .hasSize(expectedCount.toInt())
    }

    private fun taxonomyPredictionPeteEvents(): List<EventRecord> {
        return eventRecorder.allRecordedEvents().filter { it.eventKey == "admin-brand_predict_taxonomy-click" }
    }
}

private fun AbstractUserTester.userToken(): Token<USER> = basicUser.token!!.toToken()
