package com.faire.carts.issues.auto_resolution

import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.actions.CreateBrandInvoiceCartAction
import com.faire.carts.proto.CreateBrandInvoiceCartRequest
import com.faire.carts.retailers.RetailerUserTester
import com.faire.carts.test.BrandUserTester
import com.faire.carts.test.ProductBuilder
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_CART
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.Transactor
import com.faire.products.inventory.InventoryQuantity.Quantity
import com.faire.proto.data.Product.State.NOT_FOR_SALE
import com.faire.tasks.TestTaskRunner
import com.faire.test.RunJobs
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.Duration
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class AutoResolutionTaskTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var taskRunner: TestTaskRunner

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var autoResolutionTaskConfigWriter: TestAutoResolutionTaskConfigWriter

    @Inject
    private lateinit var createBrandInvoiceCartAction: CreateBrandInvoiceCartAction

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject lateinit var transactor: Transactor

    private lateinit var retailer: RetailerUserTester

    @BeforeEach
    fun setup() {
        retailer = retailerUserTesterFactory.create()
        autoResolutionTaskConfigWriter.createSyncConfig()
    }

    @Test
    @RunJobs
    fun `will publish jobs for brand carts with active issues`() {
        val brandCart1Info = createBrandsAndProductsAddToCart()
        val brandCart2Info = createBrandsAndProductsAddToCart()
        createBrandsAndProductsAddToCart()

        val brandCartTokens = retailer
            .getCart()
            .brandCarts
            .asSequence()
            .filter { it.brandToken in setOf(brandCart1Info.brandToken.id, brandCart2Info.brandToken.id) }
            .map { it.token!!.toToken<BRAND_CART>() }
            .toList()

        testSetupHelper.updateBrand(brandCart1Info.brandToken) { event -> event.copy(active = false) }
        testSetupHelper.updateProduct(brandCart2Info.productTokens.last()) { event -> event.copy(state = NOT_FOR_SALE) }

        taskRunner.runTask<AutoResolutionTask>()

        val publishedJobs = jobPublisher.takePublishedJobs<AutoResolutionJob>()
        assertThat(publishedJobs.map { it.identifierToken }).containsExactlyInAnyOrderElementsOf(brandCartTokens)
    }

    @Test
    @RunJobs
    fun `will not publish jobs for brand carts with issues that were just resolved`() {
        val brandCartInfo = createBrandsAndProductsAddToCart()

        val brandCartToken = retailer.getCart().brandCarts.single().token!!.toToken<BRAND_CART>()

        testSetupHelper.updateProduct(brandCartInfo.productTokens.first()) { event -> event.copy(state = NOT_FOR_SALE) }

        taskRunner.runTask<AutoResolutionTask>()
        assertThat(jobPublisher.takePublishedJobs<AutoResolutionJob>().single().identifierToken).isEqualTo(brandCartToken)

        testSetupHelper.updateProduct(brandCartInfo.productTokens.last()) { event -> event.copy(state = NOT_FOR_SALE) }

        taskRunner.runTask<AutoResolutionTask>()
        assertThat(jobPublisher.publishedJobsCount<AutoResolutionJob>()).isEqualTo(0)

        clock.advance(AutoResolutionSyncConfig.taskRunDelay.plus(Duration.standardMinutes(1L)))
        taskRunner.runTask<AutoResolutionTask>()
        assertThat(jobPublisher.takePublishedJobs<AutoResolutionJob>().single().identifierToken).isEqualTo(brandCartToken)
    }

    @Test
    @RunJobs
    fun `will not publish jobs for brand carts with issues that are draft orders`() {
        val brand = testSetupHelper.createBrand()
        val brandUser = brandUserTesterFactory.create(brandToken = brand.token)
        val product = productBuilderProvider.get().build(brand)
        val request = CreateBrandInvoiceCartRequest(
            retailerToken = retailer.retailerToken.id,
            brandToken = brand.token.id,
            cartToken = Token.generate<CART>().id,
        )
        val cartToken = createBrandInvoiceCartAction.CreateBrandInvoiceCart(request).cartToken!!.toToken<CART>()
        testSetupHelper.createBrandInvoice(brand.token, retailer.retailerToken, cartToken)
        val productOption = product.options.single()
        brandUser.addToBrandInvoiceCart(
            cartToken = cartToken,
            product = product.productEvent,
            productOption = productOption,
            isForBrandInvoice = true,
        )

        testSetupHelper.setProductOptionAvailableQuantity(productOption, Quantity.Zero)

        taskRunner.runTask<AutoResolutionTask>()

        assertThat(jobPublisher.takePublishedJobs<AutoResolutionJob>()).isEmpty()
    }

    private fun createBrandsAndProductsAddToCart(): CartInfo {
        val brand = testSetupHelper.createBrand()
        val product1 = productBuilderProvider.get().build(brand)
        val product2 = productBuilderProvider.get().build(brand)

        retailer.addToCart(product1)
        retailer.addToCart(product2)

        return CartInfo(
            brandToken = brand.token,
            productTokens = listOf(product1.token, product2.token),
        )
    }
}

private data class CartInfo(
    val brandToken: Token<BRAND>,
    val productTokens: List<Token<PRODUCT>>,
)
