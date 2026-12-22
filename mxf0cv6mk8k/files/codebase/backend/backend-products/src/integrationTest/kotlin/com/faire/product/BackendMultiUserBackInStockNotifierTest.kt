package com.faire.product

import com.faire.backend.braze.BackendBrazeModule
import com.faire.catalogs.products.createBackInStockNotification
import com.faire.catalogs.products.updateProduct
import com.faire.catalogs.products.updateProductOption
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.jobqueue.TestJobPublisher
import com.faire.proto.data.Brand
import com.faire.proto.data.Product.BrandAvailability.IN_STOCK
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import com.faire.proto.data.Product.State.FOR_SALE
import com.faire.proto.data.Product.State.SALES_PAUSED
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductVariation
import com.faire.scenario.TestScenarioRunner
import com.faire.settings.ProductSetting
import com.faire.settings.Settings
import com.faire.test.FaireBackendTestRule
import com.faire.test.FaireTestRule
import com.faire.test.RunJobs
import com.faire.test.ShareInjectorByModule
import com.faire.test_scenario.BrandAndRetailerAndAdminTestScenario
import com.faire.users.BrandUserTester
import com.faire.users.RetailerUserTester
import com.faire.vendor.braze.BrazeEventName
import com.faire.vendor.braze.FakeBrazeClient
import com.google.inject.Provider
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.Duration
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.util.concurrent.TimeUnit

@TagProductArea(ProductArea.INVENTORY)
@ShareInjectorByModule(moduleName = "BrandRetailerAdminScenarioModules", modules = [BackendBrazeModule::class])
internal class BackendMultiUserBackInStockNotifierTest {
    @get:Rule
    val rule: FaireTestRule = FaireBackendTestRule.Builder()
        .withRealEmailSender()
        .addOverrideModules(BrandRetailerAdminScenarioModules)
        .build()

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var settings: Settings

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    private lateinit var testScenarioFactory: BrandAndRetailerAndAdminTestScenario.Factory

    @Inject
    private lateinit var brazeClient: FakeBrazeClient

    private lateinit var brand: Brand
    private lateinit var brandUser: BrandUserTester
    private lateinit var retailerUser: RetailerUserTester
    private lateinit var retailerSubUser1: RetailerUserTester
    private lateinit var retailerSubUser2: RetailerUserTester

    private lateinit var backendBrandEditDebounceDelay: Duration

    @Before
    fun setup() {
        val testScenario = testScenarioRunner.setup(testScenarioFactory)
        brand = testScenario.brand
        brandUser = testScenario.brandUserTester
        retailerUser = testScenario.retailerUserTester

        retailerSubUser1 = retailerUserTesterFactory.signUpSubUser(retailerUser)
        retailerSubUser2 = retailerUserTesterFactory.signUpSubUser(retailerUser)

        backendBrandEditDebounceDelay = settings.get(ProductSetting.BACKEND_BRAND_EDIT_DEBOUNCE_DELAY)
    }

    @Test
    @RunJobs
    fun `watching, un-watching and getting subscriptions for product option is at a user level`() {
        val activeOption = ProductOption(
            variations = listOf(ProductVariation("var", "Active Option")),
        )

        val backorderedOptionToCreate = ProductOption(
            variations = listOf(ProductVariation("var", "Backordered Option")),
            lifecycleState = PUBLISHED,
            state = SALES_PAUSED,
            backorderedUntilDate = clock.currentDateTime().plusDays(7).millis,
        )

        val product = productBuilderProvider.get()
            .setName("Product")
            .setProductOptions(listOf(activeOption, backorderedOptionToCreate))
            .build(brand)

        val inactiveOption = product.options.single { it.name == "Backordered Option" }

        retailerUser.notifyWhenBackInStock(inactiveOption.token!!)
        retailerSubUser1.notifyWhenBackInStock(inactiveOption.token!!)

        assertThat(retailerUser.getSubscribedBackInStock(listOf(inactiveOption.token!!)).productOptionTokens)
            .containsExactly(inactiveOption.token)
        assertThat(retailerSubUser1.getSubscribedBackInStock(listOf(inactiveOption.token!!)).productOptionTokens)
            .containsExactly(inactiveOption.token)

        clock.advance(1, TimeUnit.DAYS)

        retailerUser.deleteBackInStockNotification(inactiveOption.token!!)

        assertThat(retailerUser.getSubscribedBackInStock(listOf(inactiveOption.token!!)).productOptionTokens).isEmpty()
        // retailer sub user should still be subscribed
        assertThat(retailerSubUser1.getSubscribedBackInStock(listOf(inactiveOption.token!!)).productOptionTokens)
            .containsExactly(inactiveOption.token)
    }

    @Test
    @RunJobs
    fun `only user who subscribed to product option gets notification`() {
        val activeOption = ProductOption(
            variations = listOf(ProductVariation("var", "Active Option")),
        )

        val backorderedOptionToCreate = ProductOption(
            variations = listOf(ProductVariation("var", "Backordered Option")),
            lifecycleState = PUBLISHED,
            state = SALES_PAUSED,
            backorderedUntilDate = clock.currentDateTime().plusDays(7).millis,
        )

        val product = productBuilderProvider.get()
            .setName("Product")
            .setProductOptions(listOf(activeOption, backorderedOptionToCreate))
            .build(brand)

        val inactiveOption = product.options.single { it.name == "Backordered Option" }

        retailerSubUser1.notifyWhenBackInStock(inactiveOption.token!!)

        clock.advance(8, TimeUnit.DAYS)
        assertThat(brazeClient.getAndRemoveEvents(BrazeEventName.BACK_IN_STOCK)).isEmpty()

        serviceEventFixture.updateProductOption(inactiveOption.token!!.toToken()) { ev ->
            ev.copy(
                lifecycleState = PUBLISHED,
                state = FOR_SALE,
                brandAvailability = IN_STOCK,
            )
        }

        val backInStockEvent = serviceEventFixture.createBackInStockNotification(
            productToken = product.token!!.toToken(),
            productOptionToken = inactiveOption.token!!.toToken(),
            brandToken = brand.token!!.toToken(),
        )

        clock.advance(backendBrandEditDebounceDelay)
        jobPublisher.processDelayedJobs()
        assertBrazeEventsWereSent(product.token!!, product.name!!, "Backordered Option", listOf(retailerSubUser1.userToken))

        // republish the event
        eventBus.simulatePublish(backInStockEvent)

        assertThat(brazeClient.getAndRemoveEvents(BrazeEventName.BACK_IN_STOCK)).isEmpty()
    }

    @Test
    @RunJobs
    fun `back in stock v1 email to multiple users in same retailer`() {
        val product = productBuilderProvider.get()
            .setName("Product")
            .setBackorderedUntilDate(clock.currentDateTime().plusDays(7).millis)
            .build(brand)

        retailerSubUser1.notifyWhenBackInStock(product.token!!)
        retailerSubUser2.notifyWhenBackInStock(product.token!!)

        clock.advance(8, TimeUnit.DAYS)
        assertThat(brazeClient.getAndRemoveEvents(BrazeEventName.BACK_IN_STOCK)).isEmpty()

        serviceEventFixture.updateProduct(product.token!!.toToken()) { ev ->
            ev.copy(lifecycleState = PUBLISHED, state = FOR_SALE)
        }

        serviceEventFixture.createBackInStockNotification(
            productToken = product.token!!.toToken(),
            brandToken = brand.token!!.toToken(),
        )

        clock.advance(backendBrandEditDebounceDelay)
        jobPublisher.processDelayedJobs()
        assertBrazeEventsWereSent(
            productToken = product.token!!,
            productName = product.name!!,
            userTokens = listOf(retailerSubUser1.userToken, retailerSubUser2.userToken),
        )
    }

    private fun assertBrazeEventsWereSent(
        productToken: String,
        productName: String,
        variationName: String? = null,
        userTokens: List<String>,
    ) {
        val brazeEvents = brazeClient.getAndRemoveEvents(BrazeEventName.BACK_IN_STOCK)
        assertThat(brazeEvents).extracting<String> { it.externalId }.containsExactlyInAnyOrderElementsOf(userTokens)
        assertThat(brazeEvents).hasSize(userTokens.size)
        assertThat(brazeEvents).allSatisfy { brazeEvent ->
            assertThat(brazeEvent.properties!!.brazeBackInStockData).isNotNull()
            val backInStockData = brazeEvent.properties!!.brazeBackInStockData!!

            with(backInStockData.brand) {
                assertThat(brandToken).isEqualTo(brand.token)
                assertThat(brandName).isEqualTo(brand.name)
                assertThat(brandDescription).isEqualTo(brand.description)
            }
            with(backInStockData.product) {
                assertThat(productToken).isEqualTo(productToken)
                assertThat(productName).isEqualTo(productName)
                if (variationName != null) {
                    assertThat(variation).isEqualTo(variationName)
                }
            }
        }
    }
}
