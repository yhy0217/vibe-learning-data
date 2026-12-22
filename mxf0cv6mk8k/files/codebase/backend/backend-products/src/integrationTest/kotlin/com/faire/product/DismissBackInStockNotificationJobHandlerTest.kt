package com.faire.product

import com.faire.backend.braze.BackendBrazeModule
import com.faire.catalogs.products.createBackInStockNotification
import com.faire.catalogs.products.updateProduct
import com.faire.catalogs.products.updateProductOption
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.RETAILER_USER_NOTIFICATION
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.jobqueue.TestJobPublisher
import com.faire.proto.data.Product.BrandAvailability.IN_STOCK
import com.faire.proto.data.Product.BrandAvailability.OUT_OF_STOCK
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import com.faire.proto.data.Product.LifecycleState.UNPUBLISHED
import com.faire.proto.data.Product.State.FOR_SALE
import com.faire.proto.data.Product.State.SALES_PAUSED
import com.faire.proto.data.ProductVariation
import com.faire.proto.retailer.RetailerUserNotificationType.BACK_IN_STOCK_PUSH_PERSISTED
import com.faire.retailers.notifications.RetailerUserNotificationManager
import com.faire.retailers.notifications.RetailerUserNotificationSetting.ENABLE_BACK_IN_STOCK_RICH_HUB_PERSISTENCE_261105
import com.faire.retailers.notifications.RetailerUserNotificationTestHelper
import com.faire.settings.ProductSetting
import com.faire.settings.Settings
import com.faire.settings.SettingsMutator
import com.faire.test.BrandBuilder
import com.faire.test.FaireBackendTestRule
import com.faire.test.RunJobs
import com.faire.test.ShareInjectorByModule
import com.faire.users.RetailerUserTester
import com.google.inject.Provider
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.junit.Before
import org.junit.Rule
import org.junit.Test

@TagProductArea(ProductArea.INVENTORY)
@ShareInjectorByModule(
    moduleName = "ProductIntegrationTestModules",
    modules = [BackendBrazeModule::class],
)
internal class DismissBackInStockNotificationJobHandlerTest {
    @get:Rule
    val rule = FaireBackendTestRule.Builder()
        .addOverrideModules(ProductIntegrationTestModules)
        .build()

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var retailerUserNotificationManager: RetailerUserNotificationManager

    @Inject
    private lateinit var notificationTestHelper: RetailerUserNotificationTestHelper

    @Inject
    private lateinit var jobHandler: DismissBackInStockNotificationJobHandler

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var settings: Settings

    private lateinit var brandToken: Token<BRAND>
    private lateinit var productToken: Token<PRODUCT>
    private lateinit var optionAToken: Token<PRODUCT_OPTION>
    private lateinit var optionBToken: Token<PRODUCT_OPTION>
    private lateinit var retailerUser: RetailerUserTester

    @Before
    fun setup() {
        notificationTestHelper.setActiveNotifications(BACK_IN_STOCK_PUSH_PERSISTED)
        settingsMutator.writeSingleValue(ENABLE_BACK_IN_STOCK_RICH_HUB_PERSISTENCE_261105, true)

        val brand = brandBuilderProvider.get().setName("brand").build()
        val product = productBuilderProvider.get()
            .addProductOption(listOf(ProductVariation("size", "small")), "smallSKU1") {
                availableUnits = 10L
                lifecycleState = PUBLISHED
            }
            .addProductOption(listOf(ProductVariation("size", "large")), "largeSKU1") {
                availableUnits = 10L
                lifecycleState = PUBLISHED
            }
            .build(brand)

        brandToken = brand.token!!.toToken()
        productToken = product.token!!.toToken()
        optionAToken = product.options[0].token!!.toToken()
        optionBToken = product.options[1].token!!.toToken()

        retailerUser = retailerUserTesterFactory.signUp()
    }

    @Test
    @RunJobs
    fun `dismisses a notification when its triggering option matches`() {
        val notificationToken = createNotificationForOption(optionAToken)
        serviceEventFixture.updateProductOption(optionAToken) { event ->
            event.copy(state = SALES_PAUSED, brandAvailability = OUT_OF_STOCK)
        }

        val jobRun = jobHandler.handle(DismissBackInStockNotificationJob(productToken, optionAToken))

        assertThat(jobRun).isEqualTo(JobRun.done())
        assertThat(isActive(notificationToken)).isFalse()
    }

    @Test
    @RunJobs
    fun `does not dismiss a notification recorded against a different, still for-sale option`() {
        val notificationToken = createNotificationForOption(optionAToken)
        // option B goes out of stock, but the active notification is about option A, which remains for sale
        serviceEventFixture.updateProductOption(optionBToken) { event ->
            event.copy(state = SALES_PAUSED, brandAvailability = OUT_OF_STOCK)
        }

        jobHandler.handle(DismissBackInStockNotificationJob(productToken, optionBToken))

        assertThat(isActive(notificationToken)).isTrue()
    }

    @Test
    @RunJobs
    fun `does not dismiss when the option has already restocked before the job runs`() {
        val notificationToken = createNotificationForOption(optionAToken)
        // option A goes out of stock and back in stock again before the dismiss job the listener
        // published for the stockout gets a chance to run; stop the test harness from auto-running
        // that job so we can simulate it arriving late, after the restock
        jobPublisher.runJobs(false)
        serviceEventFixture.updateProductOption(optionAToken) { event ->
            event.copy(state = SALES_PAUSED, brandAvailability = OUT_OF_STOCK)
        }
        serviceEventFixture.updateProductOption(optionAToken) { event ->
            event.copy(state = FOR_SALE, brandAvailability = IN_STOCK)
        }

        jobHandler.handle(DismissBackInStockNotificationJob(productToken, optionAToken))

        assertThat(isActive(notificationToken)).isTrue()
    }

    @Test
    @RunJobs
    fun `dismisses a stale option-level job even when the option is for sale if the product itself is not`() {
        val notificationToken = createNotificationForOption(optionAToken)
        serviceEventFixture.updateProduct(productToken) { event ->
            event.copy(lifecycleState = UNPUBLISHED)
        }

        jobHandler.handle(DismissBackInStockNotificationJob(productToken, optionAToken))

        assertThat(isActive(notificationToken)).isFalse()
    }

    @Test
    @RunJobs
    fun `unpublishing the option dismisses its notification end to end`() {
        val notificationToken = createNotificationForOption(optionAToken)

        serviceEventFixture.updateProductOption(optionAToken) { event ->
            event.copy(lifecycleState = UNPUBLISHED)
        }

        assertThat(isActive(notificationToken)).isFalse()
    }

    @Test
    @RunJobs
    fun `unpublishing the product dismisses its notification end to end`() {
        val notificationToken = createNotificationForOption(optionAToken)

        serviceEventFixture.updateProduct(productToken) { event ->
            event.copy(lifecycleState = UNPUBLISHED)
        }

        assertThat(isActive(notificationToken)).isFalse()
    }

    @Test
    @RunJobs
    fun `a product-level dismissal ignores which option the notification recorded`() {
        val notificationToken = createNotificationForOption(optionAToken)
        serviceEventFixture.updateProductOption(optionAToken) { event ->
            event.copy(state = SALES_PAUSED, brandAvailability = OUT_OF_STOCK)
        }
        serviceEventFixture.updateProductOption(optionBToken) { event ->
            event.copy(state = SALES_PAUSED, brandAvailability = OUT_OF_STOCK)
        }
        serviceEventFixture.updateProduct(productToken) { event ->
            event.copy(state = SALES_PAUSED)
        }

        jobHandler.handle(DismissBackInStockNotificationJob(productToken, productOptionToken = null))

        assertThat(isActive(notificationToken)).isFalse()
    }

    private fun createNotificationForOption(optionToken: Token<PRODUCT_OPTION>?): Token<RETAILER_USER_NOTIFICATION> {
        retailerUser.notifyWhenBackInStock((optionToken ?: productToken).id)

        serviceEventFixture.createBackInStockNotification(
            productToken = productToken,
            brandToken = brandToken,
            productOptionToken = optionToken,
        )
        clock.advance(settings.get(ProductSetting.BACKEND_BRAND_EDIT_DEBOUNCE_DELAY))
        jobPublisher.processDelayedJobs()

        return notificationTestHelper.assertActiveNotificationExists(retailerUser, BACK_IN_STOCK_PUSH_PERSISTED)
    }

    private fun isActive(notificationToken: Token<RETAILER_USER_NOTIFICATION>): Boolean {
        return retailerUserNotificationManager.findNotification(
            retailerToken = retailerUser.retailerToken.toToken(),
            userToken = retailerUser.getUserToken(),
            retailerUserNotificationToken = notificationToken,
        ) != null
    }
}
