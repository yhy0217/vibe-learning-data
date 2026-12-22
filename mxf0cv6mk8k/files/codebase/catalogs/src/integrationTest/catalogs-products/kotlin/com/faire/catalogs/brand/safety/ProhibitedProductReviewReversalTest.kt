package com.faire.catalogs.brand.safety

import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.brand.safety.metrics.ProductLifecycleStateRestoreMetric
import com.faire.catalogs.brand.safety.metrics.ProductLifecycleStateRestoreMetric.Labels.RESULT
import com.faire.catalogs.brand.safety.metrics.ProductLifecycleStateRestoreMetric.Result
import com.faire.catalogs.internal_product_reviews.createInternalProductReview
import com.faire.catalogs.internal_product_reviews.updateInternalProductReview
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.products.CatalogsRPCServiceClientTestModule
import com.faire.catalogs.proto.BulkUpdateProductLifecycleStateRequest
import com.faire.catalogs.proto.BulkUpdateProductLifecycleStateRequest.ProductLifecycleStateUpdate
import com.faire.catalogs.proto.BulkUpdateProductLifecycleStateResponse
import com.faire.catalogs.proto.CatalogsRPCServiceClient
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.common.Token
import com.faire.common.TokenType.INTERNAL_PRODUCT_REVIEW
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.observability.metrics.test.TestMetricsExtension
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.proto.data.InternalProductReview.ResolutionAction.PRODUCT_UNPUBLISHED_AND_HIDDEN
import com.faire.proto.data.InternalProductReview.State.APPROVED
import com.faire.proto.data.InternalProductReview.State.DENIED_SAFETY
import com.faire.proto.data.Product
import com.faire.proto.data.Product.LifecycleState.DRAFT
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import com.faire.proto.data.Product.LifecycleState.SOFT_DELETED
import com.faire.proto.data.Product.LifecycleState.UNPUBLISHED
import com.google.inject.Provider
import com.google.inject.util.Modules
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SAFETY)
@ExtendWith(TestMetricsExtension::class)
internal class ProhibitedProductReviewReversalTest {
    @MiskTestModule
    private val module = Modules.combine(
        TestCatalogsAppModule,
        CatalogsRPCServiceClientTestModule,
    )

    @Inject
    private lateinit var catalogsRPCServiceClient: CatalogsRPCServiceClient

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    private lateinit var brand: BrandEvent

    @BeforeEach
    fun setUp() {
        brand = brandBuilderProvider.get().build()
    }

    @Test
    fun `republishes a prohibited product when the denial is approved while the replicated review is stale`() {
        val productToken = createUnpublishedProduct()
        val reviewToken = createUnpublishedAndHiddenDenial(productToken, lifecycleStateBeforeRejection = PUBLISHED)

        val publishResponse = updateLifecycleState(productToken, PUBLISHED)

        assertThat(publishResponse.errorsByProductToken).containsOnlyKeys(productToken.id)
        assertThat(getLifecycleState(productToken)).isEqualTo(UNPUBLISHED)

        approve(reviewToken)

        assertThat(getLifecycleState(productToken)).isEqualTo(PUBLISHED)
        assertThatMetric(ProductLifecycleStateRestoreMetric)
            .withLabels(RESULT withValue Result.RESTORED)
            .hasCountOf(1)
    }

    @Test
    fun `restores a draft product when the denial is approved`() {
        val productToken = createUnpublishedProduct()
        val reviewToken = createUnpublishedAndHiddenDenial(productToken, lifecycleStateBeforeRejection = DRAFT)

        approve(reviewToken)

        assertThat(getLifecycleState(productToken)).isEqualTo(DRAFT)
    }

    @Test
    fun `republishes when the approval is the first replicated event for the review`() {
        val productToken = createUnpublishedProduct()

        serviceEventFixture.createInternalProductReview(
            productToken = productToken,
            state = APPROVED,
            productLifecycleStateBeforeRejection = PUBLISHED,
        )

        assertThat(getLifecycleState(productToken)).isEqualTo(PUBLISHED)
    }

    @Test
    fun `does not republish when an approved review is replayed`() {
        val productToken = createUnpublishedProduct()
        val reviewToken = createUnpublishedAndHiddenDenial(productToken, lifecycleStateBeforeRejection = PUBLISHED)
        approve(reviewToken)
        updateLifecycleState(productToken, UNPUBLISHED)

        approve(reviewToken)

        assertThat(getLifecycleState(productToken)).isEqualTo(UNPUBLISHED)
    }

    @Test
    fun `does not change a product that is no longer unpublished`() {
        val productToken = createUnpublishedProduct()
        val reviewToken = createUnpublishedAndHiddenDenial(productToken, lifecycleStateBeforeRejection = PUBLISHED)
        updateLifecycleState(productToken, SOFT_DELETED)

        approve(reviewToken)

        assertThat(getLifecycleState(productToken)).isEqualTo(SOFT_DELETED)
        assertThatMetric(ProductLifecycleStateRestoreMetric)
            .withLabels(RESULT withValue Result.SKIPPED_NOT_UNPUBLISHED)
            .hasCountOf(1)
        assertThatMetric(ProductLifecycleStateRestoreMetric)
            .withLabels(RESULT withValue Result.RESTORED)
            .recordedNoMetrics()
    }

    private fun createUnpublishedProduct(): Token<PRODUCT> {
        val productToken = productBuilderProvider.get().build(brand).token!!.toToken<PRODUCT>()
        updateLifecycleState(productToken, UNPUBLISHED)
        return productToken
    }

    private fun createUnpublishedAndHiddenDenial(
        productToken: Token<PRODUCT>,
        lifecycleStateBeforeRejection: Product.LifecycleState,
    ): Token<INTERNAL_PRODUCT_REVIEW> {
        return serviceEventFixture.createInternalProductReview(
            productToken = productToken,
            state = DENIED_SAFETY,
            resolutionAction = PRODUCT_UNPUBLISHED_AND_HIDDEN,
            productLifecycleStateBeforeRejection = lifecycleStateBeforeRejection,
        ).token
    }

    private fun approve(reviewToken: Token<INTERNAL_PRODUCT_REVIEW>) {
        serviceEventFixture.updateInternalProductReview(reviewToken) { event ->
            event.copy(state = APPROVED, resolutionAction = null)
        }
    }

    private fun updateLifecycleState(
        productToken: Token<PRODUCT>,
        lifecycleState: Product.LifecycleState,
    ): BulkUpdateProductLifecycleStateResponse {
        return catalogsRPCServiceClient.BulkUpdateProductsLifecycleState().executeBlocking(
            request = BulkUpdateProductLifecycleStateRequest(
                updates = listOf(ProductLifecycleStateUpdate(productToken.id, lifecycleState)),
            ),
        )
    }

    private fun getLifecycleState(productToken: Token<PRODUCT>): Product.LifecycleState? {
        return transactor.callPrimaryReadOnly { session ->
            ProductQueries.findByTokenOrNull(session, productToken)?.states?.lifecycleState
        }
    }
}
