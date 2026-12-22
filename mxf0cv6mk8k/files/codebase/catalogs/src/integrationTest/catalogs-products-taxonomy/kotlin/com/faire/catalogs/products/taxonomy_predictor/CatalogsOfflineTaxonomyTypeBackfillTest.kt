package com.faire.catalogs.products.taxonomy_predictor

import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.client.events.taxonomy_prediction.TaxonomyPredictionReviewRequestEvent
import com.faire.catalogs.persistence.queries.ProductTaxonomyTypeSourceQueries
import com.faire.catalogs.products.createProduct
import com.faire.catalogs.products.getProduct
import com.faire.catalogs.taxonomy.createTaxonomyType
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.catalogs.test.users.AdminUserTester
import com.faire.catalogs.test_scenario.CatalogsBrandAndRetailerAndAdminTestScenario
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.common.toToken
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.toBrandProductUpdate
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.proto.data.ProductFeedbackData
import com.faire.proto.data.ProductTaxonomyTypeSource.Status
import com.faire.proto.data.TaxonomyType
import com.faire.scenario.TestScenarioRunner
import com.faire.test.RunJobs
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val BRAND_PROVIDED_TAXONOMY = "Stuff"
private const val ADMIN_PROVIDED_TAXONOMY = "Things"
private const val DS_PROVIDED_TAXONOMY = "Prediction"

@MiskTest(startService = true)
@TagProductArea(ProductArea.TAXONOMY)
internal class CatalogsOfflineTaxonomyTypeBackfillTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    private lateinit var testScenarioFactory: CatalogsBrandAndRetailerAndAdminTestScenario.Factory

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var eventBus: TestEventBus

    private lateinit var brand: BrandEvent
    private lateinit var brandUser: BrandUserTester
    private lateinit var adminUser: AdminUserTester
    private lateinit var brandProvidedTaxonomyType: TaxonomyType
    private lateinit var brandProvidedTaxonomyTypeToken: Token<TAXONOMY_TYPE>
    private lateinit var adminProvidedTaxonomyType: TaxonomyType
    private lateinit var adminProvidedTaxonomyTypeToken: Token<TAXONOMY_TYPE>
    private lateinit var dsProvidedTaxonomyType: TaxonomyType
    private lateinit var dsProvidedTaxonomyTypeToken: Token<TAXONOMY_TYPE>

    @BeforeEach
    fun setup() {
        val testScenario = testScenarioRunner.setup(testScenarioFactory)
        brandUser = testScenario.brandUserTester
        brand = brandUser.brand
        adminUser = testScenario.adminUserTester
        brandProvidedTaxonomyType = adminUser.createTaxonomyType(BRAND_PROVIDED_TAXONOMY)
        adminProvidedTaxonomyType = adminUser.createTaxonomyType(ADMIN_PROVIDED_TAXONOMY)
        dsProvidedTaxonomyType = adminUser.createTaxonomyType(DS_PROVIDED_TAXONOMY)
        brandProvidedTaxonomyTypeToken = brandProvidedTaxonomyType.token!!.toToken()
        adminProvidedTaxonomyTypeToken = adminProvidedTaxonomyType.token!!.toToken()
        dsProvidedTaxonomyTypeToken = dsProvidedTaxonomyType.token!!.toToken()
    }

    @Test
    @RunJobs
    fun `offline backfill job overrides admin provided taxonomy`() {
        val productToken = adminUser.createProduct(
            productBuilderProvider.get().getDraftProduct(brand.token.id).toBrandProductUpdate().copy(
                taxonomyType = adminProvidedTaxonomyType,
            ),
        ).product!!.token!!.toToken<PRODUCT>()

        assertTaxonomyTypeAndSource(productToken, adminProvidedTaxonomyTypeToken, Status.SPECIFIED_BY_BRAND)

        jobPublisher.publish(
            OfflineTaxonomyCorrectionJob(
                productToken = productToken.id,
                taxonomyTypeToken = dsProvidedTaxonomyTypeToken.id,
                requiresReview = false,
            ),
        )

        assertTaxonomyTypeAndSource(productToken, dsProvidedTaxonomyTypeToken, Status.INFERRED_BY_DS)
    }

    @Test
    @RunJobs
    fun `offline backfill job overrides brand provided taxonomy`() {
        val productToken = brandUser.createProduct(
            productBuilderProvider.get().getDraftProduct(brand.token.id).toBrandProductUpdate().copy(
                taxonomyType = brandProvidedTaxonomyType,
            ),
        ).product!!.token!!.toToken<PRODUCT>()

        assertTaxonomyTypeAndSource(productToken, brandProvidedTaxonomyTypeToken, Status.SPECIFIED_BY_BRAND)

        jobPublisher.publish(
            OfflineTaxonomyCorrectionJob(
                productToken = productToken.id,
                taxonomyTypeToken = dsProvidedTaxonomyTypeToken.id,
                requiresReview = false,
            ),
        )

        assertTaxonomyTypeAndSource(productToken, dsProvidedTaxonomyTypeToken, Status.INFERRED_BY_DS)
    }

    @Test
    @RunJobs
    fun `offline backfill job will publish TaxonomyPredictionReviewRequestEvent`() {
        val productToken = brandUser.createProduct(
            productBuilderProvider.get().getDraftProduct(brand.token.id).toBrandProductUpdate().copy(
                taxonomyType = brandProvidedTaxonomyType,
            ),
        ).product!!.token!!.toToken<PRODUCT>()

        jobPublisher.publish(
            OfflineTaxonomyCorrectionJob(
                productToken = productToken.id,
                taxonomyTypeToken = dsProvidedTaxonomyTypeToken.id,
                requiresReview = true,
            ),
        )
        assertTaxonomyTypeAndSource(productToken, dsProvidedTaxonomyTypeToken, Status.INFERRED_BY_DS)

        with(eventBus.takeEvents<TaxonomyPredictionReviewRequestEvent>().single()) {
            assertThat(brandToken).isEqualTo(brand.token)
            assertThat(this.productToken).isEqualTo(productToken)
            assertThat(taxonomyTypeToken).isEqualTo(dsProvidedTaxonomyTypeToken)
            assertThat(source).isEqualTo(ProductFeedbackData.Source.OFFLINE_PREDICTION)
        }
    }

    @Test
    @RunJobs
    fun `subsequent offline prediction publishes TaxonomyPredictionReviewRequestEvent`() {
        val productToken = brandUser.createProduct(
            productBuilderProvider.get().getDraftProduct(brand.token.id).toBrandProductUpdate().copy(
                taxonomyType = brandProvidedTaxonomyType,
            ),
        ).product!!.token!!.toToken<PRODUCT>()

        val otherTaxonomyTypeToken = adminUser.createTaxonomyType("Other").token!!.toToken<TAXONOMY_TYPE>()

        jobPublisher.publish(
            OfflineTaxonomyCorrectionJob(
                productToken = productToken.id,
                taxonomyTypeToken = dsProvidedTaxonomyTypeToken.id,
                requiresReview = true,
            ),
        )
        jobPublisher.publish(
            OfflineTaxonomyCorrectionJob(
                productToken = productToken.id,
                taxonomyTypeToken = otherTaxonomyTypeToken.id,
                requiresReview = true,
            ),
        )

        val events = eventBus.takeEvents<TaxonomyPredictionReviewRequestEvent>()
        assertThat(events).hasSize(2)

        with(events[0]) {
            assertThat(brandToken).isEqualTo(brand.token)
            assertThat(this.productToken).isEqualTo(productToken)
            assertThat(taxonomyTypeToken).isEqualTo(dsProvidedTaxonomyTypeToken)
            assertThat(source).isEqualTo(ProductFeedbackData.Source.OFFLINE_PREDICTION)
        }

        with(events[1]) {
            assertThat(brandToken).isEqualTo(brand.token)
            assertThat(this.productToken).isEqualTo(productToken)
            assertThat(taxonomyTypeToken).isEqualTo(otherTaxonomyTypeToken)
            assertThat(source).isEqualTo(ProductFeedbackData.Source.OFFLINE_PREDICTION)
        }
    }

    @Test
    @RunJobs
    fun `offline backfill no-ops when same taxonomy already defined by brand`() {
        val productToken = brandUser.createProduct(
            productBuilderProvider.get().getDraftProduct(brand.token.id).toBrandProductUpdate().copy(
                taxonomyType = brandProvidedTaxonomyType,
            ),
        ).product!!.token!!.toToken<PRODUCT>()

        jobPublisher.publish(
            OfflineTaxonomyCorrectionJob(
                productToken = productToken.id,
                taxonomyTypeToken = brandProvidedTaxonomyTypeToken.id,
                requiresReview = false,
            ),
        )

        assertTaxonomyTypeAndSource(productToken, brandProvidedTaxonomyTypeToken, Status.SPECIFIED_BY_BRAND)
    }

    private fun assertTaxonomyTypeAndSource(
        productToken: Token<PRODUCT>,
        taxonomyTypeToken: Token<TAXONOMY_TYPE>,
        expectedSourceStatus: Status,
    ) {
        val product = brandUser.getProduct(productToken.id)
        assertThat(product.taxonomyType!!.token).isEqualTo(taxonomyTypeToken.id)
        val sourceStatus = transactor.callPrimaryReadOnly { session ->
            ProductTaxonomyTypeSourceQueries.getOrNull(session, productToken)!!.status
        }
        assertThat(sourceStatus).isEqualTo(expectedSourceStatus)
    }
}
