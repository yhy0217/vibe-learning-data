package com.faire.shop_integration.faire.brand

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.proto.shopify.ShopifyOrder
import com.faire.proto.shopify.ShopifyOrder.DiscountCode
import com.faire.shop_integration.RetailerPosBrandLinkSettings
import com.faire.shop_integration.RetailerPosUpdateBrandSettingsRequest
import com.faire.shop_integration.syncpos.shopify.order.ShopifyOrderPullerTask
import com.faire.shop_integration.util.toBasicIso8601
import com.faire.shop_integration.util.toLongDate
import com.faire.tasks.TestTaskRunner
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.clients.shopify.FakeShopifyClient
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.Duration

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_ORDER_SYNC)
internal class BrandPushShopifyTestOrderActionTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var shopifyClient: FakeShopifyClient

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var taskRunner: TestTaskRunner

    @Test
    fun `calling push test order action sends test order to shopify`() {
        val brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()
        val response = brandsPosTester.pushShopifyTestOrder()

        assertThat(response.order_url).isEqualTo("https://pos-merchant-id.myshopify.com/admin/orders/1")

        assertThat(shopifyClient.orders).hasSize(1)

        val pushedOrder = shopifyClient.orders.values.single()
        val orderReference = pushedOrder.name
        val lineItems = pushedOrder.lineItems
        val now = clock.currentInstant()
        val expectedShipDate = now.plus(Duration.ofDays(14L))

        val orderTotal = pushedOrder.lineItems.sumOf { it.price!! * it.quantity!! }

        with(pushedOrder) {
            assertThat(sourceName).isEqualTo("faire")
            assertThat(note).contains(
                "This order was placed on Faire.",
                "The customer requested that the order ship on ${expectedShipDate.toLongDate()}.",
            )
            assertThat(financialStatus).isEqualTo(ShopifyOrder.FinancialStatus.paid)
            assertThat(currency).isEqualTo("USD")
            assertThat(totalTax).isEqualTo("0.00")
            assertThat(inventoryBehaviour).isEqualTo(ShopifyOrder.InventoryBehaviour.decrement_ignoring_policy)
            assertThat(totalLineItemsPrice).isEqualTo(orderTotal.toString())
            assertThat(tags).isEqualTo("Faire,Wholesale")
            assertThat(processedAt).isEqualTo(now.toBasicIso8601())
            assertThat(test).isTrue()
            assertThat(tags).doesNotContain("Faire-TestOrder")
            assertThat(note).doesNotStartWith("TEST ORDER. Do not ship.")
        }
        assertThat(pushedOrder.noteAttributes).containsExactly(
            ShopifyOrder.NoteAttribute(name = "Store name", value_ = "Faire Test Store"),
            ShopifyOrder.NoteAttribute(name = "Faire order number", value_ = orderReference),
            ShopifyOrder.NoteAttribute(name = "Requested ship date", value_ = expectedShipDate.toLongDate()),
            ShopifyOrder.NoteAttribute(name = "Faire commission", value_ = "-$37.00 (15.0% + $10.00 new customer fee)"),
            ShopifyOrder.NoteAttribute(name = "Faire payment processing fee", value_ = "-$4.62 (2.4% + $0.30)"),
        )
        with(pushedOrder.customer!!) {
            assertThat(firstName).isEqualTo("John")
            assertThat(lastName).isEqualTo("Smith")
            assertThat(tags).isEqualTo("Faire")
        }

        assertThat(lineItems).hasSize(4)
        with(lineItems[0]) {
            assertThat(requiresShipping).isTrue()
            assertThat(taxable).isFalse()
            assertThat(quantity).isEqualTo(6L)
            assertThat(price).isEqualTo(10.00)
            assertThat(sku).isEqualTo("0126A")
            assertThat(title).isEqualTo("Customized Product")
            assertThat(variantTitle).isEqualTo("Small")
            assertThat(properties.map { it.value_ }).containsExactlyInAnyOrder(
                "Can I have 'Red' as my custom upper text?",
                "Logo upside down",
            )
        }
        with(lineItems[1]) {
            assertThat(requiresShipping).isTrue()
            assertThat(taxable).isFalse()
            assertThat(quantity).isEqualTo(6L)
            assertThat(price).isEqualTo(10.00)
            assertThat(sku).isEqualTo("tester-product")
            assertThat(title).isEqualTo("Product with tester")
            assertThat(variantTitle).isEqualTo("Small")
            assertThat(properties).isEmpty()
        }
        with(lineItems[2]) {
            assertThat(requiresShipping).isTrue()
            assertThat(taxable).isFalse()
            assertThat(quantity).isEqualTo(1)
            assertThat(price).isEqualTo(5.00)
            assertThat(sku).isEqualTo("tester-product")
            assertThat(title).isEqualTo("Tester - Product with tester")
            assertThat(variantTitle).isEqualTo("Small")
            assertThat(properties).isEmpty()
        }
        with(lineItems[3]) {
            assertThat(requiresShipping).isTrue()
            assertThat(taxable).isFalse()
            assertThat(quantity).isEqualTo(6L)
            assertThat(price).isEqualTo(10.00)
            assertThat(sku).isEqualTo("REG-123")
            assertThat(title).isEqualTo("Regular Product")
            assertThat(variantTitle).isEqualTo("")
            assertThat(properties).isEmpty()
        }

        with(pushedOrder.shippingAddress!!) {
            assertThat(firstName).isEqualTo("John")
            assertThat(lastName).isEqualTo("Smith")
            assertThat(company).isEqualTo("Faire Test Store")
            assertThat(address1).isEqualTo("123 Shipping St")
            assertThat(zip).isEqualTo("94104")
            assertThat(city).isEqualTo("San Francisco")
            assertThat(provinceCode).isEqualTo("CA")
            assertThat(country).isEqualTo("United States")
        }
        with(pushedOrder.billingAddress!!) {
            assertThat(firstName).isEqualTo("John")
            assertThat(lastName).isEqualTo("Smith")
            assertThat(company).isEqualTo("Faire Test Store")
            assertThat(address1).isEqualTo("456 Billing Ave")
            assertThat(zip).isEqualTo("94104")
            assertThat(city).isEqualTo("San Francisco")
            assertThat(provinceCode).isEqualTo("CA")
            assertThat(country).isEqualTo("United States")
        }
        assertThat(pushedOrder.discountCodes.single()).isEqualTo(
            DiscountCode(
                code = "DISCOUNT-CODE",
                type = DiscountCode.Type.fixed_amount,
                amount = "5.00",
            ),
        )

        // Should produce no errors
        taskRunner.runTask<ShopifyOrderPullerTask>()
    }

    @Test
    fun `test order succeeds when case-size normalization is enabled with large case size`() {
        val brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()

        brandsPosTester.updateBrandSettings(
            RetailerPosUpdateBrandSettingsRequest(
                settings = brandsPosTester.getBrandSettings().copy(
                    sellingMethod = RetailerPosBrandLinkSettings.SellingMethod.CASE,
                    defaultCaseSize = 12,
                    defaultMinOrderQuantity = 12,
                ),
            ),
        )

        val response = brandsPosTester.pushShopifyTestOrder()

        assertThat(response.order_url).isNotNull()
        assertThat(shopifyClient.orders).hasSize(1)

        val pushedOrder = shopifyClient.orders.values.single()
        assertThat(pushedOrder.test).isTrue()

        val productLineItems = pushedOrder.lineItems.filter { it.requiresShipping == true }
        assertThat(productLineItems).allSatisfy { lineItem ->
            assertThat(lineItem.quantity).isGreaterThanOrEqualTo(1)
        }

        productLineItems.filter { !it.title!!.startsWith("Tester") }.forEach { lineItem ->
            assertThat(lineItem.quantity!! * lineItem.price!!).isEqualTo(60.0)
        }
    }
}
