package com.faire.product

import com.faire.api.isBadRequest
import com.faire.backend.braze.BackendBrazeModule
import com.faire.catalogs.products.createBackInStockNotification
import com.faire.catalogs.products.updateProduct
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.events.DbEventSubscriptionTable
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.proto.data.Brand
import com.faire.proto.data.EventSubscriptionType
import com.faire.proto.data.Product
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductVariation
import com.faire.proto.retailer.RetailerUserNotificationType.BACK_IN_STOCK_PUSH_PERSISTED
import com.faire.retailers.notifications.RetailerUserNotificationPushEventJob
import com.faire.retailers.notifications.RetailerUserNotificationSetting.ENABLE_BACK_IN_STOCK_RICH_HUB_PERSISTENCE_261105
import com.faire.retailers.notifications.RetailerUserNotificationTestHelper
import com.faire.scenario.TestScenarioRunner
import com.faire.settings.ProductSetting
import com.faire.settings.Settings
import com.faire.settings.SettingsMutator
import com.faire.test.FaireBackendTestRule
import com.faire.test.FaireTestRule
import com.faire.test.RunJobs
import com.faire.test.ShareInjectorByModule
import com.faire.test_scenario.BrandAndRetailerAndAdminTestScenario
import com.faire.users.BrandUserTester
import com.faire.users.RetailerUserTester
import com.faire.vendor.braze.BrazeEventName
import com.faire.vendor.braze.FakeBrazeClient
import com.faire.yawn.project.YawnProjections
import com.google.inject.Provider
import jakarta.inject.Inject
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.time.Duration
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.util.concurrent.TimeUnit

@TagProductArea(ProductArea.INVENTORY)
@ShareInjectorByModule(moduleName = "BrandRetailerAdminScenarioModules", modules = [BackendBrazeModule::class])
internal class BackendBackInStockNotifierTest {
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
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    private lateinit var testScenarioFactory: BrandAndRetailerAndAdminTestScenario.Factory

    @Inject
    private lateinit var brazeClient: FakeBrazeClient

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var notificationTestHelper: RetailerUserNotificationTestHelper

    private lateinit var brand: Brand
    private lateinit var brandToken: Token<BRAND>
    private lateinit var brandUser: BrandUserTester
    private lateinit var retailerUser: RetailerUserTester

    private lateinit var backendBrandEditDebounceDelay: Duration

    @Before
    fun setup() {
        val testScenario = testScenarioRunner.setup(testScenarioFactory)
        brand = testScenario.brand
        brandUser = testScenario.brandUserTester
        brandToken = brandUser.getBrandToken()
        retailerUser = testScenario.retailerUserTester
        backendBrandEditDebounceDelay = settings.get(ProductSetting.BACKEND_BRAND_EDIT_DEBOUNCE_DELAY)
    }

    @Test
    fun `retailer cannot watch an invalid item token`() {
        assertThatThrownBy {
            retailerUser.notifyWhenBackInStock("b_32456dfdg")
        }.isBadRequest("Item token must either be a product or a product option")
    }

    @Test
    @RunJobs
    fun `retailer gets braze email when watched product is back in stock`() {
        val productToken = productBuilderProvider.get()
            .setName("someCandle")
            .build(brand)
            .token!!.toToken<PRODUCT>()

        retailerUser.notifyWhenBackInStock(productToken.id)

        serviceEventFixture.createBackInStockNotification(productToken, brandToken)
        clock.advance(backendBrandEditDebounceDelay)
        jobPublisher.processDelayedJobs()

        assertBrazeEventWasSent(productToken = productToken.id, productName = "someCandle")
    }

    @Test
    @RunJobs
    fun `user-level treatment creates a hub notification and puts its token on the braze url`() {
        val productToken = productBuilderProvider.get()
            .setName("someCandle")
            .build(brand)
            .token!!.toToken<PRODUCT>()
        notificationTestHelper.setActiveNotifications(BACK_IN_STOCK_PUSH_PERSISTED)
        settingsMutator.writeSingleValue(ENABLE_BACK_IN_STOCK_RICH_HUB_PERSISTENCE_261105, true)

        retailerUser.notifyWhenBackInStock(productToken.id)
        serviceEventFixture.createBackInStockNotification(productToken, brandToken)
        clock.advance(backendBrandEditDebounceDelay)
        jobPublisher.processDelayedJobs()

        val brazeEvent = brazeClient.getAndRemoveEvents(BrazeEventName.BACK_IN_STOCK).single()
        val notificationToken = notificationTestHelper.assertActiveNotificationExists(
            retailerUser,
            BACK_IN_STOCK_PUSH_PERSISTED,
        )
        assertThat(brazeEvent.properties!!.url!!.toHttpUrl().queryParameter("notificationToken"))
            .isEqualTo(notificationToken.id)
        assertThat(jobPublisher.publishedJobsCount<RetailerUserNotificationPushEventJob>()).isEqualTo(0)
    }

    @Test
    @RunJobs
    fun `retailer gets braze email when watched product option is back in stock`() {
        val product = productBuilderProvider.get()
            .setName("someCandle")
            .setProductOptions(
                listOf(
                    ProductOption(
                        variations = listOf(ProductVariation("var", "turboCandle")),
                    ),
                ),
            )
            .build(brand)
        val productToken = product.token!!.toToken<PRODUCT>()
        val optionToken = product.options.single().token!!.toToken<PRODUCT_OPTION>()

        retailerUser.notifyWhenBackInStock(optionToken.id)

        serviceEventFixture.createBackInStockNotification(productToken, brandToken, optionToken)
        clock.advance(backendBrandEditDebounceDelay)
        jobPublisher.processDelayedJobs()

        assertBrazeEventWasSent(
            productToken = productToken.id,
            productName = "someCandle",
            variationName = "turboCandle",
        )
    }

    @Test
    @RunJobs
    fun `retailer does not get braze email when a watched product is unpublished before restock`() {
        val productToken = productBuilderProvider.get()
            .setName("someCandle")
            .build(brand)
            .token!!.toToken<PRODUCT>()

        retailerUser.notifyWhenBackInStock(productToken.id)
        serviceEventFixture.updateProduct(productToken) { event ->
            event.copy(lifecycleState = Product.LifecycleState.UNPUBLISHED)
        }

        serviceEventFixture.createBackInStockNotification(productToken, brandToken)
        clock.advance(backendBrandEditDebounceDelay)
        jobPublisher.processDelayedJobs()

        assertThat(brazeClient.getAndRemoveEvents(BrazeEventName.BACK_IN_STOCK)).isEmpty()
    }

    @Test
    @RunJobs
    fun `multiple retailers can watch a product for back in stock email`() {
        val product = productBuilderProvider.get()
            .setName("someCandle")
            .build(brand)
        val productToken = product.token!!.toToken<PRODUCT>()

        val retailerUser1 = retailerUserTesterFactory.signUp()
        retailerUser1.notifyWhenBackInStock(productToken.id)

        val retailerUser2 = retailerUserTesterFactory.signUp()
        retailerUser2.notifyWhenBackInStock(productToken.id)

        serviceEventFixture.createBackInStockNotification(productToken, brandToken)
        clock.advance(backendBrandEditDebounceDelay)
        jobPublisher.processDelayedJobs()

        val brazeEvents = brazeClient.getAndRemoveEvents(BrazeEventName.BACK_IN_STOCK)
        assertThat(brazeEvents).extracting<String> { it.externalId }.containsExactlyInAnyOrder(
            retailerUser1.userToken,
            retailerUser2.userToken,
        )
        for (brazeEvent in brazeEvents) {
            assertThat(brazeEvent.properties!!.brazeBackInStockData).isNotNull()
            val backInStockData = brazeEvent.properties!!.brazeBackInStockData!!
            with(backInStockData.brand) {
                assertThat(brandToken).isEqualTo(brand.token)
                assertThat(brandName).isEqualTo(brand.name)
                assertThat(brandDescription).isEqualTo(brand.description)
            }
            with(backInStockData.product) {
                assertThat(this.productToken).isEqualTo(product.token)
                assertThat(productName).isEqualTo(product.name)
            }
        }
    }

    @Test
    @RunJobs
    fun `retailer watching both for product and option gets only one back in stock email`() {
        val product = productBuilderProvider.get()
            .setName("someCandle")
            .setProductOptions(
                listOf(
                    ProductOption(
                        variations = listOf(ProductVariation("var", "turboCandle")),
                    ),
                ),
            )
            .build(brand)
        val productToken = product.token!!.toToken<PRODUCT>()
        val optionToken = product.options.single().token!!.toToken<PRODUCT_OPTION>()

        retailerUser.notifyWhenBackInStock(productToken.id)
        retailerUser.notifyWhenBackInStock(optionToken.id)

        assertThat(brazeClient.getAndRemoveEvents(BrazeEventName.BACK_IN_STOCK)).isEmpty()

        serviceEventFixture.createBackInStockNotification(productToken, brandToken, optionToken)
        clock.advance(backendBrandEditDebounceDelay)
        jobPublisher.processDelayedJobs()

        assertBrazeEventWasSent(
            productToken = productToken.id,
            productName = "someCandle",
            variationName = "turboCandle",
        )
    }

    @Test
    @RunJobs
    fun `retailer repeatedly watching a product does not send multiple emails`() {
        val product = productBuilderProvider.get()
            .setName("someCandle")
            .build(brand)

        retailerUser.notifyWhenBackInStock(product.token!!)
        clock.advance(2, TimeUnit.DAYS)
        retailerUser.notifyWhenBackInStock(product.token!!)
        assertThat(getTotalBackInStockSubscriptions()).isEqualTo(1)
        clock.advance(2, TimeUnit.DAYS)
        retailerUser.notifyWhenBackInStock(product.token!!)
        assertThat(getTotalBackInStockSubscriptions()).isEqualTo(1)

        serviceEventFixture.createBackInStockNotification(product.token!!.toToken(), brandToken)
        clock.advance(backendBrandEditDebounceDelay)
        jobPublisher.processDelayedJobs()

        // Only get one email, even though we tried to subscribe three times
        assertBrazeEventWasSent(product.token!!, product.name!!)
    }

    @Test
    @RunJobs
    fun `retailer can watch a product again after being notified by email`() {
        val product = productBuilderProvider.get()
            .setName("someCandle")
            .build(brand)

        retailerUser.notifyWhenBackInStock(product.token!!)
        val event = serviceEventFixture.createBackInStockNotification(product.token!!.toToken(), brandToken)
        clock.advance(backendBrandEditDebounceDelay)
        jobPublisher.processDelayedJobs()
        assertBrazeEventWasSent(product.token!!, product.name!!)

        repeat(2) {
            retailerUser.notifyWhenBackInStock(product.token!!)
            eventBus.simulatePublish(event)
            clock.advance(backendBrandEditDebounceDelay)
            jobPublisher.processDelayedJobs()
            assertBrazeEventWasSent(product.token!!, product.name!!)
        }
    }

    @Test
    @RunJobs
    fun `retrieve incomplete back-in-stock notification for a product without an option`() {
        val productRestockFirst = productBuilderProvider.get().build(brand)
        val productRestockFirstOptionToken = productRestockFirst.options.first().token!!
        val productRestockLater = productBuilderProvider.get().build(brand)
        val productRestockLaterOptionToken = productRestockLater.options.first().token!!
        val tokens = listOf(productRestockFirstOptionToken, productRestockLaterOptionToken)

        retailerUser.notifyWhenBackInStock(productRestockFirstOptionToken)
        retailerUser.notifyWhenBackInStock(productRestockLaterOptionToken)
        assertThat(retailerUser.getSubscribedBackInStock(tokens).productOptionTokens)
            .containsExactlyInAnyOrderElementsOf(tokens)
        assertThat(retailerUser.getSubscribedBackInStock(listOf("po_fakeToken")).productOptionTokens).isEmpty()

        val anotherRetailer = retailerUserTesterFactory.signUp()
        anotherRetailer.notifyWhenBackInStock(productRestockFirstOptionToken)
        assertThat(anotherRetailer.getSubscribedBackInStock(tokens).productOptionTokens)
            .containsExactly(productRestockFirstOptionToken)

        serviceEventFixture.createBackInStockNotification(
            productToken = productRestockFirst.token!!.toToken(),
            brandToken = brandToken,
            productOptionToken = productRestockFirstOptionToken.toToken(),
        )
        clock.advance(backendBrandEditDebounceDelay)
        jobPublisher.processDelayedJobs()

        assertThat(brazeClient.getAndRemoveEvents(BrazeEventName.BACK_IN_STOCK)).hasSize(2)
        assertThat(retailerUser.getSubscribedBackInStock(tokens).productOptionTokens)
            .containsExactly(productRestockLaterOptionToken)
        assertThat(anotherRetailer.getSubscribedBackInStock(tokens).productOptionTokens).isEmpty()

        serviceEventFixture.createBackInStockNotification(
            productToken = productRestockLater.token!!.toToken(),
            brandToken = brandToken,
            productOptionToken = productRestockLaterOptionToken.toToken(),
        )
        clock.advance(backendBrandEditDebounceDelay)
        jobPublisher.processDelayedJobs()

        assertThat(retailerUser.getSubscribedBackInStock(tokens).productOptionTokens).isEmpty()
    }

    @Test
    @RunJobs
    fun `retrieve incomplete back-in-stock notification for a product with options`() {
        val backorderedOption1 = ProductOption(
            variations = listOf(
                ProductVariation("val", "backordered option1"),
            ),
        )
        val backorderedOption2 = ProductOption(
            variations = listOf(
                ProductVariation("val", "backordered option2"),
            ),
        )

        val backorderedProductWithOptions = productBuilderProvider.get()
            .setName("Backordered product with options")
            .addProductOptions(backorderedOption1, backorderedOption2)
            .build(brand)
        val productOptionToken1 =
            backorderedProductWithOptions.options.first { it.name() == "backordered option1" }.token!!
        val productOptionToken2 =
            backorderedProductWithOptions.options.first { it.name() == "backordered option2" }.token!!
        val productOptionTokens = listOf(productOptionToken1, productOptionToken2)

        retailerUser.notifyWhenBackInStock(productOptionToken1)
        retailerUser.notifyWhenBackInStock(productOptionToken2)

        assertThat(retailerUser.getSubscribedBackInStock(productOptionTokens).productOptionTokens)
            .containsExactlyInAnyOrderElementsOf(productOptionTokens)

        serviceEventFixture.createBackInStockNotification(
            productToken = backorderedProductWithOptions.token!!.toToken(),
            brandToken = brandToken,
            productOptionToken = productOptionToken1.toToken(),
        )
        clock.advance(backendBrandEditDebounceDelay)
        jobPublisher.processDelayedJobs()
        assertThat(brazeClient.getAndRemoveEvents(BrazeEventName.BACK_IN_STOCK)).hasSize(1)

        assertThat(retailerUser.getSubscribedBackInStock(productOptionTokens).productOptionTokens)
            .contains(productOptionToken2)

        serviceEventFixture.createBackInStockNotification(
            productToken = backorderedProductWithOptions.token!!.toToken(),
            brandToken = brandToken,
            productOptionToken = productOptionToken2.toToken(),
        )
        clock.advance(backendBrandEditDebounceDelay)
        jobPublisher.processDelayedJobs()
        assertThat(brazeClient.getAndRemoveEvents(BrazeEventName.BACK_IN_STOCK)).hasSize(1)

        assertThat(retailerUser.getSubscribedBackInStock(productOptionTokens).productOptionTokens).isEmpty()
    }

    @Test
    @RunJobs
    fun `retailer can unwatch a product and not be notified`() {
        val product = productBuilderProvider.get()
            .setName("someCandle")
            .setProductOptions(
                listOf(
                    ProductOption(
                        variations = listOf(ProductVariation("var", "turboCandle")),
                    ),
                ),
            )
            .build(brand)
        val productToken = product.token!!.toToken<PRODUCT>()
        val optionToken = product.options.single().token!!.toToken<PRODUCT_OPTION>()

        retailerUser.notifyWhenBackInStock(optionToken.id)
        assertThat(retailerUser.getSubscribedBackInStock(listOf(optionToken.id)).productOptionTokens)
            .containsExactly(optionToken.id)

        retailerUser.deleteBackInStockNotification(optionToken.id)
        assertThat(retailerUser.getSubscribedBackInStock(listOf(optionToken.id)).productOptionTokens).isEmpty()

        serviceEventFixture.createBackInStockNotification(productToken, brandToken)
        clock.advance(backendBrandEditDebounceDelay)
        jobPublisher.processDelayedJobs()

        brazeClient.getAndRemoveEvents(BrazeEventName.BACK_IN_STOCK).isEmpty()
    }

    @Test
    @RunJobs
    fun `retailer can unwatch and rewatch a product to be notified`() {
        val product = productBuilderProvider.get()
            .setName("someCandle")
            .setProductOptions(
                listOf(
                    ProductOption(
                        variations = listOf(ProductVariation("var", "turboCandle")),
                    ),
                ),
            )
            .build(brand)
        val productToken = product.token!!.toToken<PRODUCT>()
        val optionToken = product.options.single().token!!.toToken<PRODUCT_OPTION>()

        retailerUser.notifyWhenBackInStock(optionToken.id)
        assertThat(retailerUser.getSubscribedBackInStock(listOf(optionToken.id)).productOptionTokens)
            .containsExactly(optionToken.id)

        retailerUser.deleteBackInStockNotification(optionToken.id)
        assertThat(retailerUser.getSubscribedBackInStock(listOf(optionToken.id)).productOptionTokens).isEmpty()

        // after deleting the notification, row in the db should still persist
        assertThat(getTotalBackInStockSubscriptions()).isEqualTo(1)

        retailerUser.notifyWhenBackInStock(optionToken.id)

        // after watching the same product option again, we should flip the flag on the existing row instead of creating a new one
        assertThat(getTotalBackInStockSubscriptions()).isEqualTo(1)

        serviceEventFixture.createBackInStockNotification(productToken, brandToken, optionToken)
        clock.advance(backendBrandEditDebounceDelay)
        jobPublisher.processDelayedJobs()

        assertBrazeEventWasSent(
            productToken = productToken.id,
            productName = "someCandle",
            variationName = "turboCandle",
        )
    }

    @Test
    @RunJobs
    fun `notify for product option removes the notification for its product`() {
        val backorderedOption1 = ProductOption(
            name = "backordered option1",
            variations = listOf(
                ProductVariation("val", "backordered option1"),
            ),
        )
        val backorderedOption2 = ProductOption(
            name = "backordered option2",
            variations = listOf(
                ProductVariation("val", "backordered option2"),
            ),
        )

        val backorderedProductWithOptions = productBuilderProvider.get()
            .setName("Backordered product with options")
            .addProductOptions(backorderedOption1, backorderedOption2)
            .build(brand)

        val productToken = backorderedProductWithOptions.token!!
        val productOptionToken1 =
            backorderedProductWithOptions.options.single { it.name() == "backordered option1" }.token!!
        val productOptionToken2 =
            backorderedProductWithOptions.options.single { it.name() == "backordered option2" }.token!!

        retailerUser.notifyWhenBackInStock(productToken)
        retailerUser.notifyWhenBackInStock(productOptionToken1)
        retailerUser.notifyWhenBackInStock(productOptionToken2)

        // The order in which these Jobs are consumed impacts the result!
        // The product-only Job is only skipped IF the product option Job completes first otherwise
        // two emails will be fired, one for the product-only and one for the product option event
        serviceEventFixture.createBackInStockNotification(
            productToken = backorderedProductWithOptions.token!!.toToken(),
            brandToken = brandToken,
            productOptionToken = productOptionToken1.toToken(),
        )
        serviceEventFixture.createBackInStockNotification(
            productToken = backorderedProductWithOptions.token!!.toToken(),
            brandToken = brandToken,
        )
        clock.advance(backendBrandEditDebounceDelay)
        jobPublisher.processDelayedJobs()
        assertBrazeEventWasSent(
            productToken = backorderedProductWithOptions.token!!,
            productName = backorderedProductWithOptions.name!!,
            variationName = backorderedOption1.name(),
        )

        serviceEventFixture.createBackInStockNotification(
            productToken = backorderedProductWithOptions.token!!.toToken(),
            brandToken = brandToken,
            productOptionToken = productOptionToken2.toToken(),
        )
        serviceEventFixture.createBackInStockNotification(
            productToken = backorderedProductWithOptions.token!!.toToken(),
            brandToken = brandToken,
        )
        clock.advance(backendBrandEditDebounceDelay)
        jobPublisher.processDelayedJobs()
        assertBrazeEventWasSent(
            productToken = backorderedProductWithOptions.token!!,
            productName = backorderedProductWithOptions.name!!,
            variationName = backorderedOption2.name(),
        )
    }

    private fun getTotalBackInStockSubscriptions(): Long {
        return transactor.callReplicaReadOnly { session ->
            session.createYawnProjectedCriteria(DbEventSubscriptionTable) { eventSubscriptions ->
                addEq(eventSubscriptions.eventType, EventSubscriptionType.BACK_IN_STOCK)
                project(YawnProjections.countDistinct(eventSubscriptions.id))
            }.uniqueResult() ?: 0
        }
    }

    private fun assertBrazeEventWasSent(
        productToken: String,
        productName: String,
        variationName: String? = null,
    ) {
        val brazeEvent = brazeClient.getAndRemoveEvents(BrazeEventName.BACK_IN_STOCK).single()
        assertThat(brazeEvent.externalId).isEqualTo(retailerUser.userToken)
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
