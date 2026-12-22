package com.faire.carts.replication

import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.retailers.RetailerUserTester
import com.faire.common.TokenType.BRAND_CART
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.jobqueue.TestJobPublisher
import com.faire.proto.data.FulfilledByFaireStatusType
import com.faire.test.ReusableModules
import com.faire.test.RunJobs
import com.google.inject.Provides
import jakarta.inject.Inject
import jakarta.inject.Named
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val TEST_TOKENS_PER_PAGE = 3
private const val TEST_TOKENS_PER_CHILD_JOB = 2
private const val ACTIVE_CART_COUNT = 5

@MiskTest(startService = true)
@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class SyncBrandCartFbfBenefitsForBrandJobHandlerTest {
    @MiskTestModule
    val module = ReusableModules.override(TestCartsAppModule())
        .with(SyncBrandCartFbfBenefitsForBrandJobHandlerTestOverrideModule)

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Test
    @RunJobs
    fun `master job fans out child jobs covering all of the brand's active carts across pages`() {
        val brand = testSetupHelper.createBrand(
            fulfilledByFaireStatus = FulfilledByFaireStatusType.ENROLLED_WITH_BENEFITS_US,
        )
        val product = testSetupHelper.publishProduct(brandToken = brand.token)
        val productOption = testSetupHelper.createProductOption(productToken = product.token)
        val brandCartTokens = (1..ACTIVE_CART_COUNT).map {
            retailerUserTesterFactory.create()
                .apply { addToCart(product, productOption, quantity = 1) }
                .getCart().brandCarts.single().token!!.toToken<BRAND_CART>()
        }

        jobPublisher.clearAllJobs()
        jobPublisher.publish(SyncBrandCartFbfBenefitsForBrandJob(brandToken = brand.token))

        val childJobs = jobPublisher.publishedJobs<SyncBrandCartFbfBenefitsForBrandCartsJob>()
        assertThat(childJobs).hasSize(3)
        assertThat(childJobs).allSatisfy { childJob ->
            assertThat(childJob.brandToken).isEqualTo(brand.token)
            assertThat(childJob.brandCartTokens.size).isLessThanOrEqualTo(TEST_TOKENS_PER_CHILD_JOB)
        }
        assertThat(childJobs.flatMap { it.brandCartTokens })
            .containsExactlyInAnyOrderElementsOf(brandCartTokens)
    }
}

private object SyncBrandCartFbfBenefitsForBrandJobHandlerTestOverrideModule : KAbstractModule() {
    @Provides
    @Named("sync-fbf-benefits-brand-cart-tokens-per-page")
    fun provideBrandCartTokensPerPage(): Int = TEST_TOKENS_PER_PAGE

    @Provides
    @Named("sync-fbf-benefits-brand-cart-tokens-per-child-job")
    fun provideBrandCartTokensPerChildJob(): Int = TEST_TOKENS_PER_CHILD_JOB
}
