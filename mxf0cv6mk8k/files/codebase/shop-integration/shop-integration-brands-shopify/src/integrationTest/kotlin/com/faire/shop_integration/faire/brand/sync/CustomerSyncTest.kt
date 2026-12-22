package com.faire.shop_integration.faire.brand.sync

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.proto.data.BrandOrder
import com.faire.proto.shopify.ShopifyCustomer
import com.faire.retailers.internal_service.InternalBrandOrder
import com.faire.retailers.internal_service.InternalOrderItem
import com.faire.shop_integration.faire.brand.BrandShopifyIntegrationTestHelper
import com.faire.shop_integration.link.brand.sync.shopify.brandorder.ShopifyBrandOrderPusherTask
import com.faire.tasks.TestTaskRunner
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.clients.faire.FakeBrandFaireInternalClient
import com.faire.test.shop_integration.clients.shopify.FakeShopifyClient
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

/**
 * Tests the Customer Sync feature. We sync customer information through orders only. So, when the brand has a new
 * order on Faire and this order is synced to Shopify, we create or update the customer information on Shopify.
 */
@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_SETUP)
internal class CustomerSyncTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var brandFaireInternalClient: FakeBrandFaireInternalClient

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var shopifyClient: FakeShopifyClient

    @Inject
    private lateinit var taskRunner: TestTaskRunner

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var brandShopifyIntegrationTestHelper: BrandShopifyIntegrationTestHelper

    private lateinit var brandsPosTester: BrandsPosTester

    @BeforeEach
    fun setup() {
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()
        brandsPosTester.togglePushOrderSetting(true)
        clock.advance(2, TimeUnit.HOURS)
    }

    @Test
    fun `customer information is synced after an order is synced`() {
        val customerFirstName = "Dhananjay"
        val customerLastName = "Nakrani"
        val customerEmail = "test@email.com"
        val customerPhone = "+1 123-456-7890"
        createOrderWithCustomer(
            customer = InternalBrandOrder.Customer(
                firstName = customerFirstName,
                lastName = customerLastName,
                email = customerEmail,
                phoneNumber = customerPhone,
            ),
        )

        clock.advance(2, TimeUnit.HOURS)
        brandsPosTester.runFaireBrandPullTasks()
        taskRunner.runTask<ShopifyBrandOrderPusherTask>()

        val customer = shopifyClient.customers.values.single()
        with(customer) {
            assertThat(firstName).isEqualTo(customerFirstName)
            assertThat(lastName).isEqualTo(customerLastName)
            assertThat(phone).isNull()
            assertThat(email).endsWith("@relay.staging.faire.dev") // Retailer did not consent to share his email
            assertThat(tags).isEqualTo("Faire")
            assertThat(acceptsMarketing).isFalse()
        }
    }

    @Test
    fun `existing customer information is not overridden after an order is synced`() {
        val customerEmail = "keepMyTags@email.com"
        val originalFirstName = "OriginalFirstName"
        val originalLastName = "OriginalLastName"
        val originalPhoneNumber = "+1 321-654-0987"
        val originalTags = "Original Tag, Second Original Tag"
        val customer = ShopifyCustomer(
            firstName = originalFirstName,
            lastName = originalLastName,
            email = customerEmail,
            tags = originalTags,
            phone = originalPhoneNumber,
            acceptsMarketing = true,
        )
        shopifyClient.createNewCustomer(customer)

        val originalCustomer = shopifyClient.customers.values.single()
        with(originalCustomer) {
            assertThat(firstName).isEqualTo(originalFirstName)
            assertThat(lastName).isEqualTo(originalLastName)
            assertThat(phone).isEqualTo(originalPhoneNumber)
            assertThat(email).isEqualTo(customerEmail)
            assertThat(tags).isEqualTo(originalTags)
            assertThat(acceptsMarketing).isTrue()
        }

        val faireCustomerFirstName = "Dhananjay"
        val faireCustomerLastName = "Nakrani"
        val faireCustomerPhone = "+1 123-456-7890"
        createOrderWithCustomer(
            customer = InternalBrandOrder.Customer(
                firstName = faireCustomerFirstName,
                lastName = faireCustomerLastName,
                email = customerEmail, // the e-mail is what defines if it is the same customer or not
                phoneNumber = faireCustomerPhone,
            ),
        )

        clock.advance(2, TimeUnit.HOURS)
        brandsPosTester.runFaireBrandPullTasks()
        taskRunner.runTask<ShopifyBrandOrderPusherTask>()

        val updatedCustomer = shopifyClient.customers.values.single()
        with(updatedCustomer) {
            assertThat(firstName).isEqualTo(originalFirstName)
            assertThat(lastName).isEqualTo(originalLastName)
            assertThat(phone).isEqualTo(originalPhoneNumber)
            assertThat(email).isEqualTo(customerEmail)
            assertThat(tags).isEqualTo("Original Tag, Second Original Tag, Faire") // Append Faire tag
            assertThat(acceptsMarketing).isTrue()
        }
    }

    private fun createOrderWithCustomer(customer: InternalBrandOrder.Customer) {
        val faireProduct = brandShopifyIntegrationTestHelper.seedSkuMatchedProducts(
            brandsPosTester = brandsPosTester,
            numberOfProductPairs = 1,
            numberOfOptionPairsPerProduct = 1,
        ).faireProducts.single()

        brandFaireInternalClient.createOrderWithDefaults(
            InternalBrandOrder(
                customer = customer,
                items = listOf(
                    InternalOrderItem(
                        brandPriceCents = 10_00L,
                        quantity = 1,
                        productToken = faireProduct.token,
                        productOptionToken = faireProduct.options.single().token,
                    ),
                ),
                processingAt = clock.currentTimeMillis(),
                state = BrandOrder.State.DELIVERED,
            ),
        )
    }
}
