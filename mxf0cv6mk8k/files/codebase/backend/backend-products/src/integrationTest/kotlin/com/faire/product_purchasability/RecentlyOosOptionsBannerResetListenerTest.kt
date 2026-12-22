package com.faire.product_purchasability

import com.faire.catalogs.products.updateProductOption
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.product.feature.ProductReadBrandUsersFeatureTestModule
import com.faire.product.feature.ProductReadFeatureTestModule
import com.faire.proto.data.Brand
import com.faire.proto.data.Product.BrandAvailability.OUT_OF_STOCK
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import com.faire.proto.data.Product.State.SALES_PAUSED
import com.faire.proto.data.ProductVariation
import com.faire.proto.data.UserMilestone.BrandMilestone.BRAND_OOS_TO_PREORDER_BANNER_DISMISSED
import com.faire.test.BrandBuilder
import com.faire.test.RunJobs
import com.faire.test.feature.FeatureTestModules
import com.faire.users.BrandMilestoneQueries
import com.faire.users.BrandUserTester
import com.faire.users.MilestoneApiModule
import com.faire.users.setBrandMilestone
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

/**
 * Minimum-viable integration coverage for the full production wiring: that
 * [ProductPurchasabilityModule] actually registers [RecentlyOosOptionsBannerResetListener] on
 * Hibernate `POST_UPDATE`, that a real option-state write via [ServiceEventFixture] produces the
 * old/new property values the listener reads, and that the published
 * [RecentlyOosOptionsBannerResetJob] is wired to and consumed by
 * [RecentlyOosOptionsBannerResetJobHandler]. Branch coverage of the reset decision and the
 * handler's DB write live in [OosToPreorderBannerResetEvaluatorTest],
 * [RecentlyOosOptionsBannerResetListenerUnitTest], and [RecentlyOosOptionsBannerResetJobHandlerTest].
 */
@TagProductArea(ProductArea.PRODUCT_PURCHASABILITY)
@MiskTest(startService = true)
internal class RecentlyOosOptionsBannerResetListenerTest {
    @MiskTestModule
    private val module = FeatureTestModules.combine(
        ProductReadFeatureTestModule,
        ProductReadBrandUsersFeatureTestModule,
        MilestoneApiModule,
        ProductPurchasabilityModule,
    )

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var transactor: Transactor

    private lateinit var brandUserTester: BrandUserTester

    private lateinit var brand: Brand

    private lateinit var optionToken: Token<PRODUCT_OPTION>

    @BeforeEach
    fun setup() {
        brand = brandBuilderProvider.get().setName("brand").build()
        brandUserTester = brandUserTesterFactory.signUp(brand.token!!)
        val product = productBuilderProvider.get()
            .addProductOption(listOf(ProductVariation("size", "small")), "smallSKU1") {
                availableUnits = 10L
                lifecycleState = PUBLISHED
            }.build(brand)

        optionToken = product.options.first().token!!.toToken()
    }

    @Test
    @RunJobs
    fun `real option state write from FOR_SALE to SALES_PAUSED resets the OOS to Preorder banner milestone`() {
        brandUserTester.setBrandMilestone(
            milestone = BRAND_OOS_TO_PREORDER_BANNER_DISMISSED,
        )
        assertMilestoneCount(1)

        serviceEventFixture.updateProductOption(optionToken) { event ->
            event.copy(
                state = SALES_PAUSED,
                brandAvailability = OUT_OF_STOCK,
            )
        }

        assertThat(jobPublisher.publishedJobsCount<RecentlyOosOptionsBannerResetJob>()).isEqualTo(1)
        assertMilestoneCount(0)
    }

    private fun assertMilestoneCount(expectedCount: Long) {
        transactor.callPrimaryReadOnly { session ->
            val dbMilestone = BrandMilestoneQueries.getBrandMilestoneByBrandAndType(
                session = session,
                brandToken = brand.token!!.toToken(),
                brandMilestone = BRAND_OOS_TO_PREORDER_BANNER_DISMISSED,
            )
            assertThat(dbMilestone?.count ?: 0).isEqualTo(expectedCount)
        }
    }
}
