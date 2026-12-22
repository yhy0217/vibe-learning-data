package com.faire.carts.replication

import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.retailers.RetailerUserTester
import com.faire.common.TokenType.BRAND_CART
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.jobqueue.TestJobPublisher
import com.faire.proto.data.FulfilledByFaireBenefitsType
import com.faire.proto.data.FulfilledByFaireStatusType
import com.faire.test.RunJobs
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class SyncBrandCartFbfBenefitsForBrandCartsJobHandlerTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Test
    @RunJobs
    fun `sets fbf benefits on active brand carts after the brand enrolls`() {
        val brand = testSetupHelper.createBrand(
            fulfilledByFaireStatus = FulfilledByFaireStatusType.NOT_ENROLLED,
        )
        val product = testSetupHelper.publishProduct(brandToken = brand.token)
        val productOption = testSetupHelper.createProductOption(productToken = product.token)
        val retailerUserTester = retailerUserTesterFactory.create().apply {
            addToCart(product, productOption, quantity = 1)
        }
        val brandCartToken = retailerUserTester.getCart().brandCarts.single().token!!.toToken<BRAND_CART>()

        assertThat(retailerUserTester.getCart().brandCarts.single().fulfilledByFaireBenefitsType).isNull()

        testSetupHelper.updateBrand(brand.token) { brandEvent ->
            brandEvent.copy(fulfilledByFaireStatus = FulfilledByFaireStatusType.ENROLLED_WITH_BENEFITS_US)
        }
        jobPublisher.publish(
            SyncBrandCartFbfBenefitsForBrandCartsJob(brandToken = brand.token, brandCartTokens = listOf(brandCartToken)),
        )

        assertThat(retailerUserTester.getCart().brandCarts.single().fulfilledByFaireBenefitsType)
            .isEqualTo(FulfilledByFaireBenefitsType.FULFILLED_BY_FAIRE_LAUNCH_BENEFITS)
    }

    @Test
    @RunJobs
    fun `clears fbf benefits on active brand carts after the brand leaves`() {
        val brand = testSetupHelper.createBrand(
            fulfilledByFaireStatus = FulfilledByFaireStatusType.ENROLLED_WITH_BENEFITS_US,
        )
        val product = testSetupHelper.publishProduct(brandToken = brand.token)
        val productOption = testSetupHelper.createProductOption(productToken = product.token)
        val retailerUserTester = retailerUserTesterFactory.create().apply {
            addToCart(product, productOption, quantity = 1)
        }
        val brandCartToken = retailerUserTester.getCart().brandCarts.single().token!!.toToken<BRAND_CART>()

        jobPublisher.publish(
            SyncBrandCartFbfBenefitsForBrandCartsJob(brandToken = brand.token, brandCartTokens = listOf(brandCartToken)),
        )

        assertThat(retailerUserTester.getCart().brandCarts.single().fulfilledByFaireBenefitsType)
            .isEqualTo(FulfilledByFaireBenefitsType.FULFILLED_BY_FAIRE_LAUNCH_BENEFITS)

        testSetupHelper.updateBrand(brand.token) { brandEvent ->
            brandEvent.copy(fulfilledByFaireStatus = FulfilledByFaireStatusType.NOT_ENROLLED)
        }
        jobPublisher.publish(
            SyncBrandCartFbfBenefitsForBrandCartsJob(brandToken = brand.token, brandCartTokens = listOf(brandCartToken)),
        )

        assertThat(retailerUserTester.getCart().brandCarts.single().fulfilledByFaireBenefitsType).isNull()
    }

    @Test
    @RunJobs
    fun `child job is idempotent when benefits are already correct`() {
        val brand = testSetupHelper.createBrand(
            fulfilledByFaireStatus = FulfilledByFaireStatusType.ENROLLED_WITH_BENEFITS_US,
        )
        val product = testSetupHelper.publishProduct(brandToken = brand.token)
        val productOption = testSetupHelper.createProductOption(productToken = product.token)
        val retailerUserTester = retailerUserTesterFactory.create().apply {
            addToCart(product, productOption, quantity = 1)
        }
        val brandCartToken = retailerUserTester.getCart().brandCarts.single().token!!.toToken<BRAND_CART>()

        repeat(2) {
            jobPublisher.publish(
                SyncBrandCartFbfBenefitsForBrandCartsJob(brandToken = brand.token, brandCartTokens = listOf(brandCartToken)),
            )
        }

        assertThat(retailerUserTester.getCart().brandCarts.single().fulfilledByFaireBenefitsType)
            .isEqualTo(FulfilledByFaireBenefitsType.FULFILLED_BY_FAIRE_LAUNCH_BENEFITS)
    }
}
