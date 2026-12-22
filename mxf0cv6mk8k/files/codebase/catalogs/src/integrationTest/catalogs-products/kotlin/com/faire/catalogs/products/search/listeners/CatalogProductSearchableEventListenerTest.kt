package com.faire.catalogs.products.search.listeners

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.internal_product_reviews.createInternalProductReview
import com.faire.catalogs.internal_product_reviews.updateInternalProductReview
import com.faire.catalogs.products.search.indexer.FakeBrandProductSearchIndexWork
import com.faire.catalogs.test_scenario.CatalogsBrandProductAdminTestScenario
import com.faire.common.Token
import com.faire.common.TokenType.INTERNAL_PRODUCT_REVIEW
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.InternalProductReview
import com.faire.proto.data.InternalProductReview.State.DENIED_SAFETY
import com.faire.proto.data.Product
import com.faire.scenario.TestScenarioRunner
import com.faire.test.RunJobs
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_PORTAL_SEARCH)
internal class CatalogProductSearchableEventListenerTest {
    @MiskTestModule
    private val module = FakeBrandProductSearchIndexWork.overriding(TestCatalogsAppModule)

    @Inject
    private lateinit var brandProductSearchIndexWork: FakeBrandProductSearchIndexWork

    @Inject
    private lateinit var testScenarioFactory: CatalogsBrandProductAdminTestScenario.Factory

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    private lateinit var product: Product
    private lateinit var productToken: Token<PRODUCT>
    private lateinit var reviewToken: Token<INTERNAL_PRODUCT_REVIEW>

    @BeforeEach
    fun setUp() {
        val testScenario = testScenarioRunner.setup(testScenarioFactory)
        product = testScenario.product
        productToken = product.token!!.toToken<PRODUCT>()

        reviewToken = Token.generate<INTERNAL_PRODUCT_REVIEW>()
        serviceEventFixture.createInternalProductReview(
            productToken = productToken,
            token = reviewToken,
            state = InternalProductReview.State.PENDING,
        )

        brandProductSearchIndexWork.reset()
    }

    @Test
    @RunJobs
    fun `creating an internal product review triggers an update event`() {
        val reviewToken = Token.generate<INTERNAL_PRODUCT_REVIEW>()
        serviceEventFixture.createInternalProductReview(
            productToken = productToken,
            token = reviewToken,
            state = InternalProductReview.State.PENDING,
        )
        assertOnlyProductRefreshed()
    }

    @Test
    @RunJobs
    fun `updating deleted field on an InternalProductReview triggers an update event`() {
        serviceEventFixture.updateInternalProductReview(reviewToken) { event ->
            event.copy(
                deleted = true,
            )
        }
        assertOnlyProductRefreshed()
    }

    @Test
    @RunJobs
    fun `updating the state field on an InternalProductReview triggers an update event`() {
        serviceEventFixture.updateInternalProductReview(reviewToken) { event ->
            event.copy(
                state = DENIED_SAFETY,
            )
        }
        assertOnlyProductRefreshed()
    }

    @Test
    @RunJobs
    fun `updating the resolutionAction field on an InternalProductReview triggers an update event`() {
        serviceEventFixture.updateInternalProductReview(reviewToken) { event ->
            event.copy(
                resolutionAction = InternalProductReview.ResolutionAction.PRODUCT_DOWNRANKED,
            )
        }
        assertOnlyProductRefreshed()
    }

    private fun assertOnlyProductRefreshed() {
        assertThat(brandProductSearchIndexWork.refreshedProducts()).isNotEmpty().containsOnly(productToken)
    }
}
