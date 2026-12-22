package com.faire.product.taxonomy_predictor

import com.faire.brand.BrandFinderModule
import com.faire.brand.BrandGetFeatureTestModule
import com.faire.brand.getBrand
import com.faire.brand.safety.DbProductReviewSnapshot
import com.faire.catalogs.client.events.taxonomy_prediction.TaxonomyPredictionReviewRequestEvent
import com.faire.catalogs.products.createProduct
import com.faire.catalogs.products.updateProduct
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.event.SingleEventConsumerModule
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.dates.BusinessDaysDataLoaderModule
import com.faire.orders.CoreShippingTimeEstimatorModule
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.product.DbBackendProduct.Companion.addEqProductToken
import com.faire.product.DbProductFeedbackTable
import com.faire.product.TaxonomyPredictionReviewRequestEventConsumer
import com.faire.product.feature.ProductReadBrandUsersFeatureTestModule
import com.faire.product.feature.ProductReadFeatureTestModule
import com.faire.product.taxonomy.BackendProductTaxonomyModule
import com.faire.promotional_events.CorePromotionalEventsModule
import com.faire.proto.data.Brand
import com.faire.proto.data.ProductFeedbackData
import com.faire.proto.data.TaxonomyType
import com.faire.proto.data.UserRole
import com.faire.scenario.TestScenarioModule
import com.faire.scenario.TestScenarioRunner
import com.faire.taxonomy.LocalProductFeedbackRecorderModule
import com.faire.taxonomy.api_feature_test.TaxonomyApiFeatureTestModule
import com.faire.taxonomy.createTaxonomyType
import com.faire.test.RunJobs
import com.faire.test.feature.FeatureTestModule
import com.faire.test.feature.FeatureTestModules
import com.faire.test_scenario.BrandAndAdminTestScenario
import com.faire.users.AdminUserTester
import com.faire.users.BrandUserTester
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val DS_PROVIDED_TAXONOMY = "Prediction"

@TagProductArea(ProductArea.TAXONOMY)
@MiskTest(startService = true)
internal class BackendOfflineTaxonomyTypeBackfillTest {
    @MiskTestModule
    private val module = FeatureTestModules.combine(
        ProductReadFeatureTestModule,
        ProductReadBrandUsersFeatureTestModule,
        BrandGetFeatureTestModule,
        TestScenarioModule,
        TaxonomyApiFeatureTestModule,
        TaxonomyPredictorTestModule,
    )

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    private lateinit var testScenarioFactory: BrandAndAdminTestScenario.Factory

    @Inject
    private lateinit var adminUserTesterFactory: AdminUserTester.Factory

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var transactor: Transactor

    private lateinit var brand: Brand
    private lateinit var brandToken: Token<BRAND>
    private lateinit var brandUser: BrandUserTester
    private lateinit var adminUser: AdminUserTester
    private lateinit var dsProvidedTaxonomyType: TaxonomyType
    private lateinit var dsProvidedTaxonomyTypeToken: Token<TAXONOMY_TYPE>

    @BeforeEach
    fun setup() {
        val testScenario = testScenarioRunner.setup(testScenarioFactory)
        brandUser = testScenario.brandUserTester
        brand = brandUser.getBrand()
        brandToken = brandUser.getBrandToken()
        adminUser = adminUserTesterFactory.create(additionalRoles = listOf(UserRole.TAXONOMY_EDITOR))
        dsProvidedTaxonomyType = adminUser.createTaxonomyType(DS_PROVIDED_TAXONOMY).type!!
        dsProvidedTaxonomyTypeToken = dsProvidedTaxonomyType.token!!.toToken()
    }

    @Test
    @RunJobs
    fun `TaxonomyPredictionReviewRequestEvent will create a taxonomy type product feedback`() {
        val productToken = serviceEventFixture.createProduct(
            brandToken = brandToken,
            taxonomyTypeToken = dsProvidedTaxonomyTypeToken,
        ).token

        eventBus.simulatePublish(
            TaxonomyPredictionReviewRequestEvent(
                brandToken = brandToken,
                productToken = productToken,
                taxonomyTypeToken = dsProvidedTaxonomyTypeToken,
                source = ProductFeedbackData.Source.OFFLINE_PREDICTION,
            ),
        )

        assertPendingFeedback(productToken)
    }

    @Test
    @RunJobs
    fun `subsequent TaxonomyPredictionReviewRequestEvent refreshes taxonomy type feedback`() {
        val productToken = serviceEventFixture.createProduct(
            brandToken = brandToken,
            taxonomyTypeToken = dsProvidedTaxonomyTypeToken,
        ).token

        val otherTaxonomyTypeToken = adminUser.createTaxonomyType("Other").type!!.token!!.toToken<TAXONOMY_TYPE>()

        eventBus.simulatePublish(
            TaxonomyPredictionReviewRequestEvent(
                brandToken = brandToken,
                productToken = productToken,
                taxonomyTypeToken = dsProvidedTaxonomyTypeToken,
                source = ProductFeedbackData.Source.OFFLINE_PREDICTION,
            ),
        )

        // Offline correction job runs again upstream with different taxonomy type
        serviceEventFixture.updateProduct(
            productToken = productToken,
        ) { productEvent ->
            productEvent.copy(
                taxonomyTypeToken = otherTaxonomyTypeToken,
            )
        }

        eventBus.simulatePublish(
            TaxonomyPredictionReviewRequestEvent(
                brandToken = brandToken,
                productToken = productToken,
                taxonomyTypeToken = otherTaxonomyTypeToken,
                source = ProductFeedbackData.Source.OFFLINE_PREDICTION,
            ),
        )
        assertPendingFeedback(productToken)
    }

    private fun assertPendingFeedback(productToken: Token<PRODUCT>) {
        transactor.callPrimaryReadOnly { session ->
            val dbPendingReview = session.createYawnCriteria(DbProductFeedbackTable) { productFeedback ->
                addEqProductToken(productFeedback.product, productToken)
                addEq(productFeedback.status, ProductFeedbackData.Status.PENDING)
            }.uniqueResult()
            assertThat(dbPendingReview).isNotNull()
        }
    }
}

private object TaxonomyPredictorTestModule : FeatureTestModule(
    entityRoots = setOf(DbProductReviewSnapshot::class),
    includes = listOf(TaxonomyPredictorBindingsModule),
)

private object TaxonomyPredictorBindingsModule : KAbstractModule() {
    override fun configure() {
        install(LocalProductFeedbackRecorderModule)
        install(BackendProductTaxonomyModule)
        install(SingleEventConsumerModule.create<TaxonomyPredictionReviewRequestEventConsumer>())
        install(BrandFinderModule)
        install(BusinessDaysDataLoaderModule)
        install(CorePromotionalEventsModule)
        install(CoreShippingTimeEstimatorModule)
    }
}
