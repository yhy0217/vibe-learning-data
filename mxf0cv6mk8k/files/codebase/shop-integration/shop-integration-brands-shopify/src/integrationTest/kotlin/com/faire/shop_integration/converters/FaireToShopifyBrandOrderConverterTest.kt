package com.faire.shop_integration.converters

import com.faire.address.Country
import com.faire.address.Country.AUS
import com.faire.common.SecureRandomString
import com.faire.common.Token
import com.faire.common.TokenType.ADDRESS
import com.faire.common.TokenType.BRAND_DISCOUNT
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.common.TokenType.ITEM_CUSTOMIZATION
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestErrorAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.time.TestClock
import com.faire.money.MoneyUtils
import com.faire.orders.brand_orders.CoreBrandOrderSetting.ENABLE_ADMIN_BRAND_TEST_ORDERS_260914
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.proto.currency.CurrencyUnit
import com.faire.proto.data.Address
import com.faire.proto.data.BrandOrder
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.FreeShippingInformation.FreeShippingReason
import com.faire.proto.data.FreeShippingInformation.FreeShippingReason.INSIDER_MEMBERSHIP_BASIC_PARTNERSHIP_FD_T0_FREE_SHIPPING
import com.faire.proto.data.Product
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import com.faire.proto.data.Product.LifecycleState.UNPUBLISHED
import com.faire.proto.data.ProductVariation
import com.faire.proto.data.StateOrProvince.AUS_VIC
import com.faire.proto.data.TaxItem
import com.faire.proto.iso3166.ISO3166Alpha3
import com.faire.proto.shopify.ShopifyLineItem
import com.faire.proto.shopify.ShopifyOrder
import com.faire.proto.shopify.ShopifyOrder.NoteAttribute
import com.faire.proto.shopify.ShopifyProduct
import com.faire.proto.shopify.ShopifyProductVariant
import com.faire.retailers.internal_service.InternalBrandDiscount
import com.faire.retailers.internal_service.InternalBrandOrder
import com.faire.retailers.internal_service.InternalOrderItem
import com.faire.retailers.internal_service.InternalOrderItem.InternalTaxItem
import com.faire.settings.SettingsMutator
import com.faire.settings.ShopIntegrationSetting.ENABLE_NON_SHIPPABLE_SHOPIFY_DISCOUNT_LINE_ITEM_260528
import com.faire.settings.ShopIntegrationSetting.IS_ADMIN_TEST_ORDER_RETAILER
import com.faire.shop_integration.BrandShopifySettings
import com.faire.shop_integration.RetailerPosBrandLinkSettings.SellingMethod
import com.faire.shop_integration.RetailerPosUpdateBrandSettingsRequest
import com.faire.shop_integration.converters.ConversionConstants.FAIRE_TEST_ORDER_NOTE
import com.faire.shop_integration.converters.ConversionConstants.FAIRE_TEST_ORDER_TAG
import com.faire.shop_integration.converters.ConversionConstants.REQUESTED_SHIP_DATE
import com.faire.shop_integration.faire.brand.BrandShopifyIntegrationTestHelper
import com.faire.shop_integration.faire.brand.order_match.FaireBrandOrderMatchQueries
import com.faire.shop_integration.link.brand.sync.shopify.brandorder.BrandOrderMatchConverter
import com.faire.shop_integration.util.toLongDate
import com.faire.test.LogLevel
import com.faire.test.WithLogLevel
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.clients.faire.FakeBrandFaireInternalClient
import com.faire.test.shop_integration.clients.shopify.FakeShopifyClient
import com.faire.test.shop_integration.clients.shopify.FakeShopifyWebhookService
import com.faire.test.shop_integration.integration.ShopifyIntegrationTester
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.ObjectAssert
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.time.temporal.ChronoUnit
import java.util.concurrent.TimeUnit
import kotlin.math.round

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_ORDER_SYNC)
internal class FaireToShopifyBrandOrderConverterTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var brandFaireInternalClient: FakeBrandFaireInternalClient

    @Inject
    private lateinit var shopifyClient: FakeShopifyClient

    @Inject
    private lateinit var shopifyWebhookService: FakeShopifyWebhookService

    @Inject
    private lateinit var shopifyIntegrationTester: ShopifyIntegrationTester

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var brandOrderMatchConverter: BrandOrderMatchConverter

    @Inject
    private lateinit var brandShopifyIntegrationTestHelper: BrandShopifyIntegrationTestHelper

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    private lateinit var brandsPosTester: BrandsPosTester

    @BeforeEach
    fun setup() {
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()

        clock.advance(2, TimeUnit.HOURS)
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `convert to shopify order with correct matches`() {
        brandsPosTester.updateBrandSettings { settings ->
            settings.copy(
                order_tags = listOf("Faire", "Wholesale"),
                deduct_tester_inventory = false,
                shopify_settings = BrandShopifySettings(
                    order_payment = BrandShopifySettings.OrderPaymentType.PAID,
                    order_commission = BrandShopifySettings.OrderCommissionType.AS_NOTE,
                    order_name = BrandShopifySettings.OrderNameType.FAIRE_BRAND_ORDER_TOKEN,
                ),
            )
        }

        // 1. Create Faire product and product options
        val faireProducts = mutableListOf<Product>()
        for (i in 0..3) {
            faireProducts += productBuilderProvider.get()
                .setName("Jalebi Fafda - $i")
                .setLifecycleState(PUBLISHED)
                .setUnitMultiplier(1L)
                .addProductOption(
                    productVariants = listOf(ProductVariation(name = "Style", value_ = "A$i")),
                ) { lifecycleState = PUBLISHED }
                .build(brandsPosTester.brandToken)
        }
        brandsPosTester.runFaireBrandPullTasks()

        // 2. Create shopify products and variants
        val shopifyProducts = mutableListOf<ShopifyProduct>()
        for (i in 0..3) {
            shopifyProducts += shopifyClient.addProduct(
                ShopifyProduct(
                    title = "Shopify Jalebi Fafda - $i",
                    variants = listOf(
                        ShopifyProductVariant(option1 = "Shopify With Sambharo - $i", sku = "sambharo"),
                        ShopifyProductVariant(option1 = "Shopify With Chilli - $i", sku = "chilli"),
                    ),
                ),
            )
        }
        shopifyIntegrationTester.runPullTasks()

        // 3. Create option matches
        for (i in listOf(1, 3)) {
            brandsPosTester.matchSingle(
                faireProducts[i].options[0].token!!.toToken(),
                shopifyProducts[i].variants[0].id!!.toString(),

                releaseConflictingMatches = true,
            )
        }

        // 4. Create Faire brand order
        val expectedShipInstant = clock.currentInstant().plus(420, ChronoUnit.DAYS)
        val requestedShipInstant = clock.currentInstant().plus(42, ChronoUnit.DAYS)
        val order = brandFaireInternalClient.createOrderWithDefaults(
            InternalBrandOrder(
                retailerToken = "r_defaulttoken",
                state = BrandOrder.State.NEW,
                expectedShipDate = expectedShipInstant.toEpochMilli(),
                requestedShipDate = requestedShipInstant.toEpochMilli(),
                items = listOf(
                    InternalOrderItem(
                        productToken = faireProducts[1].token,
                        productName = faireProducts[1].name,
                        productOptionToken = faireProducts[1].options[0].token,
                        productOptionName = faireProducts[1].options[0].name,
                        quantity = 42,
                        brandPriceCents = 420,
                        sku = "ABC-123",
                        includesTester = true,
                        testerPriceCents = 420_00,
                        customizations = buildCustomizations(2),
                        taxItems = listOf(
                            InternalTaxItem(
                                name = "GST",
                                retailerAmount = moneyOf(21, CurrencyUnit.USD),
                                brandAmount = moneyOf(21, CurrencyUnit.USD),
                                brandAdjustmentAmountMinor = 0,
                                adjustmentAmountCents = 0,
                                country = ISO3166Alpha3.USA,
                                state = "Washington",
                                informationalOnly = false,
                                refundedAmountCents = 0,
                                taxRate = 0.05,
                                taxType = TaxItem.Type.GST,
                                taxableItemType = TaxItem.TaxableItemType.ORDER_ITEM,
                                initialBrandOrderToken = "bo_token5678",
                                brandTaxTreatment = TaxItem.BrandTaxTreatment.PAYOUT,
                            ),
                            InternalTaxItem(
                                name = "PST",
                                retailerAmount = moneyOf(29, CurrencyUnit.USD),
                                brandAmount = moneyOf(29, CurrencyUnit.USD),
                                brandAdjustmentAmountMinor = 0,
                                adjustmentAmountCents = 0,
                                country = ISO3166Alpha3.USA,
                                state = "Washington",
                                informationalOnly = false,
                                refundedAmountCents = 0,
                                taxRate = 0.07,
                                taxType = TaxItem.Type.PST,
                                taxableItemType = TaxItem.TaxableItemType.ORDER_ITEM,
                                initialBrandOrderToken = "bo_token5678",
                                brandTaxTreatment = TaxItem.BrandTaxTreatment.PAYOUT,
                            ),
                            InternalTaxItem(
                                name = "HST",
                                retailerAmount = moneyOf(55, CurrencyUnit.USD),
                                brandAmount = moneyOf(55, CurrencyUnit.USD),
                                brandAdjustmentAmountMinor = 0,
                                adjustmentAmountCents = 0,
                                country = ISO3166Alpha3.USA,
                                state = "Washington",
                                informationalOnly = false,
                                refundedAmountCents = 0,
                                taxRate = 0.13140000,
                                taxType = TaxItem.Type.HST,
                                taxableItemType = TaxItem.TaxableItemType.ORDER_ITEM,
                                initialBrandOrderToken = "bo_token5678",
                                brandTaxTreatment = TaxItem.BrandTaxTreatment.PAYOUT,
                            ),
                        ),
                    ),
                ),
                shippingAddress = Address(
                    token = "a_address001",
                    name = "John Shipping",
                    address1 = "420 Haha St",
                    city = "Seattle",
                    state = "Washington",
                ),
                billingAddress = Address(
                    token = "a_address007",
                    name = "John Billing",
                    address1 = "420 Haha St",
                    city = "Seattle",
                    state = "Washington",
                ),
                retailerName = "Best company ever!",
                customer = InternalBrandOrder.Customer(
                    firstName = "Dhananjay",
                    lastName = "Nakrani",
                    email = "test@email.com",
                    phoneNumber = "+1 905-999-2244",
                ),
                discounts = listOf(
                    InternalBrandDiscount(
                        "bd_fafda_flat",
                        "yum-😋-jalebi-fafda-flat",
                        InternalBrandDiscount.DiscountType.FLAT_AMOUNT,
                        moneyOf(42_00L, CurrencyUnit.USD),
                        0,
                        true,
                    ),
                    InternalBrandDiscount(
                        "bd_fafda_pct",
                        "yum-😋-jalebi-fafda-percentage",
                        InternalBrandDiscount.DiscountType.PERCENTAGE,
                        moneyOf(0, CurrencyUnit.USD),
                        10_00,
                        false,
                    ),
                ),
                commission = InternalBrandOrder.InternalCommission(
                    amount = moneyOf(10_00L, CurrencyUnit.USD),
                    bps = 5_00,
                ),
                payoutFee = InternalBrandOrder.InternalPayoutFee(
                    amount = moneyOf(1_00, CurrencyUnit.USD),
                    bps = 3_00,
                ),
                insiderInformation = InternalBrandOrder.InsiderInformation(
                    brandInsiderPartnerShippingCost = moneyOf(3_17L, CurrencyUnit.USD),
                    brandInsiderPartnerWillingnessToPay = 13_00,
                ),
                estimateShippingCost = moneyOf(49_47L, CurrencyUnit.USD),
                freeShippingReason = INSIDER_MEMBERSHIP_BASIC_PARTNERSHIP_FD_T0_FREE_SHIPPING,
            ),
        )
        val orderItem = order.items.single()
        val orderItemPriceCents = orderItem.quantity!! * orderItem.brandPriceCents!! + orderItem.testerPriceCents!!
        clock.advance(2, TimeUnit.HOURS)
        brandsPosTester.runFaireBrandPullTasks()

        val shopifyOrder = convertToShopifyOrder(order.token!!)!!
        val brandOrderToken = order.token!!.toToken<BRAND_ORDER>()
        with(shopifyOrder) {
            assertThat(name).isEqualTo("#${brandOrderToken.forCustomer()}")
            assertThat(sourceName).isEqualTo("faire")
            assertThat(sourceIdentifier).isEqualTo(brandOrderToken.forCustomer())
            assertThat(sourceUrl).isEqualTo("https://www.faire.com/brand-portal/orders/${brandOrderToken.id}")
            assertThat(currency).isEqualTo(order.brandCurrency.toString())
            assertThat(totalTax).isEqualTo("1.05")
            assertThat(taxesIncluded).isFalse()
            assertThat(inventoryBehaviour).isEqualTo(ShopifyOrder.InventoryBehaviour.decrement_ignoring_policy)
            assertThat(totalLineItemsPrice)
                .isEqualTo((orderItemPriceCents / 100.0).toString())
            assertThat(financialStatus).isEqualTo(ShopifyOrder.FinancialStatus.paid)
            assertThat(tags).isEqualTo("Faire,Wholesale")
            assertThat(buyerAcceptsMarketing).isNull() // Do not override Customer marketing preference on Shopify
            assertThat(fulfillmentStatus).isNull()
            assertThat(test).isFalse()
            assertThat(phone).isEqualTo(order.customer!!.phoneNumber)

            assertThat(noteAttributes).containsExactly(
                NoteAttribute("Store name", "Best company ever!"),
                NoteAttribute("Faire order number", "#${brandOrderToken.forCustomer()}"),
                NoteAttribute("Requested ship date", requestedShipInstant.toLongDate()),
                NoteAttribute("Faire commission", "-$10.00 (5.0%)"),
                NoteAttribute("Faire payment processing fee", "-$1.00 (3.0%)"),
                // total 494_73, estimate 49_47 = 9.99% +/- 1.5% = 8.4% - 11.4%
                NoteAttribute("Insider free shipping", "- $[8-11% of order value]\nFinal cost available on Faire"),
            )
        }

        assertThat(shopifyOrder.lineItems).hasSize(2)
        with(shopifyOrder.lineItems[0]) {
            assertThat(title).isEqualTo("Shopify Jalebi Fafda - 1")
            assertThat(variantTitle).isEqualTo("Shopify With Sambharo - 1")
            assertThat(price).isEqualTo(4.2)
            assertThat(requiresShipping).isTrue()
            assertThat(taxable).isTrue()
            assertThat(taxLines).hasSize(3)
            assertThat(taxLines.single { it.title == "GST" }).isEqualTo(
                ShopifyLineItem.TaxLine(
                    title = "GST",
                    price = "0.21",
                    channelLiable = false,
                    rate = 0.05,
                ),
            )
            assertThat(taxLines.single { it.title == "PST" }).isEqualTo(
                ShopifyLineItem.TaxLine(
                    title = "PST",
                    price = "0.29",
                    channelLiable = false,
                    rate = 0.07,
                ),
            )
            assertThat(taxLines.single { it.title == "HST" }).isEqualTo(
                ShopifyLineItem.TaxLine(
                    title = "HST",
                    price = "0.55",
                    channelLiable = false,
                    rate = 0.1314,
                ),
            )
            assertThat(sku).isEqualTo("ABC-123")

            assertThat(properties).hasSize(2)
            assertThat(properties).containsExactlyInAnyOrder(
                ShopifyLineItem.Property("Customization", "😋 yum 0 😋"),
                ShopifyLineItem.Property("Customization", "😋 yum 1 😋"),
            )
        }
        with(shopifyOrder.lineItems[1]) {
            assertThat(title).isEqualTo("Tester - Shopify Jalebi Fafda - 1")
            assertThat(variantTitle).isEqualTo("Shopify With Sambharo - 1")
            assertThat(price).isEqualTo(420.0)
            assertThat(requiresShipping).isTrue()
            assertThat(taxable).isFalse()

            // tester not linked to shopify product due to deduct_tester_inventory = false
            assertThat(productId).isNull()
            assertThat(variantId).isNull()

            assertThat(properties).isEmpty()
        }

        val expectedNoteLines = """
      This order was placed on Faire.

      The customer requested that the order ship on ${requestedShipInstant.toLongDate()}.
        """.trimIndent().lines()
        val actualNoteLines = shopifyOrder.note!!.lines()
        assertThat(actualNoteLines).hasSize(3)
        assertThat(actualNoteLines.size).isEqualTo(expectedNoteLines.size)
        for ((actual, expected) in (actualNoteLines zip expectedNoteLines)) {
            assertThat(actual).isEqualTo(expected)
        }

        val shippingAddress = order.shippingAddress!!
        with(shopifyOrder.shippingAddress!!) {
            assertThat(address1).isEqualTo(shippingAddress.address1)
            assertThat(address2).isEqualTo(shippingAddress.address2)
            assertThat(city).isEqualTo(shippingAddress.city)
            assertThat("$firstName $lastName").isEqualTo(shippingAddress.name)
        }

        val billingAddress = order.billingAddress!!
        with(shopifyOrder.billingAddress!!) {
            assertThat(address1).isEqualTo(billingAddress.address1)
            assertThat(address2).isEqualTo(billingAddress.address2)
            assertThat(city).isEqualTo(billingAddress.city)
            assertThat("$firstName $lastName").isEqualTo(billingAddress.name)
        }

        with(shopifyOrder.customer!!) {
            assertThat(acceptsMarketing).isFalse()
            assertThat(firstName).isEqualTo(order.customer!!.firstName)
            assertThat(lastName).isEqualTo(order.customer!!.lastName)
            assertThat(phone).isNull()
            assertThat(email).isNull()
            assertThat(tags).isEqualTo("Faire")
        }

        assertThat(shopifyOrder.discountCodes.single()).isEqualTo(
            ShopifyOrder.DiscountCode(
                "101.64",
                "yum-😋-jalebi-fafda-flat, yum-😋-jalebi-fafda-percentage",
                ShopifyOrder.DiscountCode.Type.fixed_amount,
            ),
        )

        // with settings
        var newBrandSettings = brandsPosTester.getBrandSettings().copy(
            order_tags = listOf("haha", "hihi"),
            deduct_tester_inventory = true,
            shopify_settings = BrandShopifySettings(
                order_payment = BrandShopifySettings.OrderPaymentType.AUTHORIZED,
                order_commission = BrandShopifySettings.OrderCommissionType.AS_LINE_ITEM,
                order_name = BrandShopifySettings.OrderNameType.SHOPIFY_ORDER_NUMBER,
            ),
        )
        clock.advance(2, TimeUnit.HOURS)
        brandsPosTester.updateBrandSettings(RetailerPosUpdateBrandSettingsRequest(newBrandSettings))
        val order2 = convertToShopifyOrder(order.token!!)!!
        assertThat(order2.tags).isEqualTo("haha,hihi")
        assertThat(order2.name).isNullOrEmpty()
        with(order2.lineItems[1]) {
            assertThat(title).isEqualTo("Tester - Shopify Jalebi Fafda - 1")

            // tester line item is linked to a shopify product, so should have productId and variant Id
            assertThat(productId).isEqualTo(shopifyProducts[1].id.toString())
            assertThat(variantId).isEqualTo(shopifyProducts[1].variants[0].id)
        }
        // commission as the 3rd line item
        assertThat(order2.lineItems[2]).assertCommissionShopifyLineItem(
            expectedPropertyValue = "5.0%",
            expectedPrice = -10.0,
        )
        // payout fee as the 4th line item
        assertThat(order2.lineItems[3]).assertPayoutFeeShopifyLineItem(
            expectedPropertyValue = "3.0%",
            expectedPrice = -1.00,
        )

        // OrderCommissionType.DO_NOT_SHOW
        newBrandSettings = brandsPosTester.getBrandSettings().copy(
            shopify_settings = BrandShopifySettings(
                order_commission = BrandShopifySettings.OrderCommissionType.DO_NOT_SHOW,
            ),
        )
        brandsPosTester.updateBrandSettings(RetailerPosUpdateBrandSettingsRequest(newBrandSettings))
        val order3 = convertToShopifyOrder(order.token!!)!!
        // commission shouldn't be in line item as well as notes
        assertThat(order3.lineItems.map { it.title }).doesNotContain("Faire commission")
        assertThat(order3.noteAttributes.map { it.name }).doesNotContain("Faire commission")
    }

    @Test
    fun `do not sync customer phone number when phone number is invalid`() {
        val faireProduct = brandShopifyIntegrationTestHelper.seedSkuMatchedProducts(
            brandsPosTester = brandsPosTester,
            numberOfProductPairs = 1,
            numberOfOptionPairsPerProduct = 1,
        ).faireProducts.single()

        val brandOrder = brandFaireInternalClient.createOrderWithDefaults(
            InternalBrandOrder(
                customer = InternalBrandOrder.Customer(
                    firstName = "Dhananjay",
                    lastName = "Nakrani",
                    email = "test@email.com",
                    phoneNumber = "+1 123-456-7890",
                ),
                items = listOf(
                    InternalOrderItem(
                        brandPriceCents = 10_00L,
                        quantity = 1,
                        productToken = faireProduct.token,
                        productOptionToken = faireProduct.options.single().token,
                    ),
                ),
            ),
        )
        clock.advance(2, TimeUnit.HOURS)
        brandsPosTester.runFaireBrandPullTasks()
        shopifyIntegrationTester.runPullTasks()

        assertThat(brandOrder.customer?.phoneNumber).isNotNull()

        val shopifyOrder = convertToShopifyOrder(brandOrder.token!!)!!

        with(shopifyOrder) {
            assertThat(phone).isNull()
            assertThat(customer!!.phone).isNull()
        }
    }

    @Test
    fun `back or replacement orders add the original brand order token to the note attributes`() {
        val originalBrandOrderToken = Token.generate<BRAND_ORDER>()
        val faireProduct = createFaireProduct()
        val faireOption = faireProduct.options.single()
        shopifyClient.addProduct(
            ShopifyProduct(
                variants = listOf(
                    ShopifyProductVariant(
                        sku = faireOption.brandCode,
                    ),
                ),
            ),
        )
        val brandOrder = brandFaireInternalClient.createOrderWithDefaults(
            InternalBrandOrder(
                originalBrandOrderToken = originalBrandOrderToken.id,
                retailerName = "Best company ever!",
                items = listOf(
                    InternalOrderItem(
                        productOptionToken = faireOption.token,
                        productToken = faireProduct.token,
                    ),
                ),
            ),
        )

        brandsPosTester.runFaireBrandPullTasks()
        shopifyIntegrationTester.runPullTasks()

        val shopifyOrder = convertToShopifyOrder(brandOrder.token!!)!!
        with(shopifyOrder) {
            assertThat(noteAttributes).hasSize(4)
            assertThat(noteAttributes).containsExactly(
                NoteAttribute("Store name", "Best company ever!"),
                NoteAttribute("Faire order number", "#${brandOrder.token!!.toToken<BRAND_ORDER>().forCustomer()}"),
                NoteAttribute("Original Faire order number", "#${originalBrandOrderToken.forCustomer()}"),
                NoteAttribute("Requested ship date", "ASAP"),
            )
        }
    }

    @Test
    fun `convert to shopify order with missing option matches`() {
        val faireProductName = "FD-156864 test product"
        val faireProductOptionName = "FD-156864 test product option name"
        val faireProduct = productBuilderProvider.get()
            .setName(faireProductName)
            .setLifecycleState(PUBLISHED)
            .setUnitMultiplier(1L)
            .addProductOption(
                productVariants = listOf(ProductVariation(name = "Style", value_ = "A")),
            ) { lifecycleState = PUBLISHED }
            .build(brandsPosTester.brandToken)
        val order = brandFaireInternalClient.createOrderWithDefaults(
            InternalBrandOrder(
                retailerToken = "r_defaulttoken",
                state = BrandOrder.State.NEW,
                items = listOf(
                    InternalOrderItem(
                        productToken = faireProduct.token,
                        productOptionToken = faireProduct.options[0].token,
                        productName = faireProductName,
                        productOptionName = faireProductOptionName,
                    ),
                ),
            ),
        )
        brandsPosTester.runFaireBrandPullTasks()

        with(convertToShopifyOrder(order.token!!)!!.lineItems.single()) {
            assertThat(title).isEqualTo(faireProductName)
            assertThat(variantTitle).isEqualTo(faireProductOptionName)
            assertThat(productId).isNull()
            assertThat(variantId).isNull()
        }
    }

    @Test
    fun `convert to shopify order with labeled and image customizations`() {
        val faireProduct = productBuilderProvider.get()
            .setName("Customizable product")
            .setLifecycleState(PUBLISHED)
            .setUnitMultiplier(1L)
            .addProductOption(
                productVariants = listOf(ProductVariation(name = "Style", value_ = "A")),
            ) { lifecycleState = PUBLISHED }
            .build(brandsPosTester.brandToken)
        val order = brandFaireInternalClient.createOrderWithDefaults(
            InternalBrandOrder(
                retailerToken = "r_defaulttoken",
                state = BrandOrder.State.NEW,
                items = listOf(
                    InternalOrderItem(
                        productToken = faireProduct.token,
                        productOptionToken = faireProduct.options[0].token,
                        customizations = listOf(
                            InternalOrderItem.Customization(
                                token = Token.generate<ITEM_CUSTOMIZATION>().id,
                                type = "TEXT",
                                value_ = "ABC",
                                label = "Monogram",
                            ),
                            InternalOrderItem.Customization(
                                token = Token.generate<ITEM_CUSTOMIZATION>().id,
                                type = "IMAGE",
                                value_ = "logo.png",
                                label = "Logo",
                                fileUrl = "https://cdn.faire.com/logo.png",
                            ),
                        ),
                    ),
                ),
            ),
        )
        brandsPosTester.runFaireBrandPullTasks()

        with(convertToShopifyOrder(order.token!!)!!.lineItems.single()) {
            assertThat(properties).containsExactlyInAnyOrder(
                ShopifyLineItem.Property("Customization - Monogram", "ABC"),
                ShopifyLineItem.Property("Customization - Logo", "https://cdn.faire.com/logo.png"),
            )
        }
    }

    @Test
    fun `convert to shopify order will use shopify sku if Faire sku is missing or empty string`() {
        val faireProduct = productBuilderProvider.get()
            .setName("Fafda")
            .setLifecycleState(PUBLISHED)
            .setUnitMultiplier(1L)
            .addProductOption(
                productVariants = listOf(ProductVariation(name = "Style", value_ = "A")),
            ) { lifecycleState = PUBLISHED }
            .addProductOption(
                productVariants = listOf(ProductVariation(name = "Style", value_ = "B")),
            ) { lifecycleState = PUBLISHED }
            .addProductOption(
                productVariants = listOf(ProductVariation(name = "Style", value_ = "C")),
            ) { lifecycleState = PUBLISHED }
            .addProductOption(
                productVariants = listOf(ProductVariation(name = "Style", value_ = "D")),
            ) { lifecycleState = PUBLISHED }
            .build(brandsPosTester.brandToken)

        brandsPosTester.runFaireBrandPullTasks()

        val shopifyProduct = shopifyClient.addProduct(
            ShopifyProduct(
                title = "Shopify Product A",
                variants = listOf(
                    ShopifyProductVariant(title = "Shopify With Sambharo", sku = "sambharo", option1 = "A"),
                    ShopifyProductVariant(title = "Shopify With Fauda", sku = "fauda", option1 = "B"),
                    ShopifyProductVariant(title = "Shopify With One More", sku = null, option1 = "C"),
                    ShopifyProductVariant(title = "Shopify With Again", sku = null, option1 = "D"),
                ),
            ),
        )

        clock.advance(2, TimeUnit.HOURS)
        shopifyIntegrationTester.runPullTasks()

        for ((faireOption, shopifyVariant) in faireProduct.options.zip(shopifyProduct.variants)) {
            brandsPosTester.matchSingle(
                faireOption.token!!.toToken(),
                shopifyVariant.id!!.toString(),

                releaseConflictingMatches = true,
            )
        }

        val order = brandFaireInternalClient.createOrderWithDefaults(
            InternalBrandOrder(
                retailerToken = "r_defaulttoken",
                state = BrandOrder.State.NEW,
                items = listOf(
                    InternalOrderItem(
                        sku = null,
                        productOptionToken = faireProduct.options[0].token,
                        productToken = faireProduct.token,
                    ),
                    InternalOrderItem(
                        sku = "",
                        productOptionToken = faireProduct.options[1].token,
                        productToken = faireProduct.token,
                    ),
                    InternalOrderItem(
                        sku = "WXL52",
                        productOptionToken = faireProduct.options[2].token,
                        productToken = faireProduct.token,
                    ),
                    InternalOrderItem(
                        sku = null,
                        productOptionToken = faireProduct.options[3].token,
                        productToken = faireProduct.token,
                    ),
                ),
            ),
        )
        clock.advance(2, TimeUnit.HOURS)
        brandsPosTester.runFaireBrandPullTasks()

        val shopifyOrder = convertToShopifyOrder(order.token!!)!!
        assertThat(shopifyOrder.lineItems[0].sku).isEqualTo("sambharo")
        assertThat(shopifyOrder.lineItems[1].sku).isEqualTo("fauda")
        assertThat(shopifyOrder.lineItems[2].sku).isEqualTo("WXL52")
        assertThat(shopifyOrder.lineItems[3].sku).isEqualTo(null)
    }

    @Test
    fun `missing customer first or last name defaults to sensible names`() {
        val originalBrandOrderToken = Token.generate<BRAND_ORDER>()
        val faireProduct = createFaireProduct()
        val faireOption = faireProduct.options.single()
        shopifyClient.addProduct(
            ShopifyProduct(
                variants = listOf(
                    ShopifyProductVariant(
                        sku = faireOption.brandCode,
                    ),
                ),
            ),
        )
        val brandOrder = brandFaireInternalClient.createOrderWithDefaults(
            InternalBrandOrder(
                originalBrandOrderToken = originalBrandOrderToken.id,
                items = listOf(
                    InternalOrderItem(
                        productOptionToken = faireOption.token,
                        productToken = faireProduct.token,
                    ),
                ),
            ),
        )

        clock.advance(2, TimeUnit.HOURS)
        brandsPosTester.runFaireBrandPullTasks()
        shopifyIntegrationTester.runPullTasks()

        val shopifyOrder = convertToShopifyOrder(brandOrder.token!!)!!
        with(shopifyOrder.customer!!) {
            assertThat(acceptsMarketing).isFalse()
            assertThat(firstName).isEqualTo("Faire")
            assertThat(lastName).isEqualTo("Customer")
            assertThat(tags).isEqualTo("Faire")
        }
    }

    @Test
    fun `address names are converted into first and last name`() {
        val faireProduct = createFaireProduct()
        val faireOption = faireProduct.options.single()
        shopifyClient.addProduct(
            ShopifyProduct(
                variants = listOf(
                    ShopifyProductVariant(
                        sku = faireOption.brandCode,
                    ),
                ),
            ),
        )
        val orderItems = listOf(
            InternalOrderItem(
                productOptionToken = faireOption.token,
                productToken = faireProduct.token,
            ),
        )

        val shippingAddress = Address(
            address1 = "321 Fake st.",
            city = "Seattle",
            state = "Washington",
            postalCode = "90293",
            country = Country.USA.name,
        )

        val orderWithoutName = brandFaireInternalClient.createOrderWithDefaults(
            InternalBrandOrder(
                items = orderItems,
                shippingAddress = shippingAddress,
                retailerName = "Best company ever!",
            ),
        )
        val orderWith1WordName = brandFaireInternalClient.createOrderWithDefaults(
            InternalBrandOrder(
                items = orderItems,
                shippingAddress = shippingAddress.copy(name = "AAA"),
                retailerName = "Best company ever!",
            ),
        )
        val orderWith2WordName = brandFaireInternalClient.createOrderWithDefaults(
            InternalBrandOrder(
                items = orderItems,
                shippingAddress = shippingAddress.copy(name = "AAA BBB"),
                retailerName = "Best company ever!",
            ),
        )
        val orderWith3WordName = brandFaireInternalClient.createOrderWithDefaults(
            InternalBrandOrder(
                items = orderItems,
                shippingAddress = shippingAddress.copy(name = "AAA BBB CCC"),
                retailerName = "Best company ever!",
            ),
        )
        val orderWithWhitespaceAroundName = brandFaireInternalClient.createOrderWithDefaults(
            InternalBrandOrder(
                items = orderItems,
                shippingAddress = shippingAddress.copy(name = " AAA BBB CCC "),
                retailerName = "Best company ever!",
            ),
        )

        brandsPosTester.runFaireBrandPullTasks()
        shopifyIntegrationTester.runPullTasks()

        with(convertToShopifyOrder(orderWithoutName.token!!)!!.shippingAddress!!) {
            assertThat(firstName).isEqualTo("Faire")
            assertThat(lastName).isEqualTo("Faire")
        }
        with(convertToShopifyOrder(orderWith1WordName.token!!)!!.shippingAddress!!) {
            assertThat(firstName).isEqualTo("AAA")
            assertThat(lastName).isEqualTo("Faire")
        }
        with(convertToShopifyOrder(orderWith2WordName.token!!)!!.shippingAddress!!) {
            assertThat(firstName).isEqualTo("AAA")
            assertThat(lastName).isEqualTo("BBB")
        }
        with(convertToShopifyOrder(orderWith3WordName.token!!)!!.shippingAddress!!) {
            assertThat(firstName).isEqualTo("AAA")
            assertThat(lastName).isEqualTo("BBB CCC")
        }
        with(convertToShopifyOrder(orderWithWhitespaceAroundName.token!!)!!.shippingAddress!!) {
            assertThat(firstName).isEqualTo("AAA")
            assertThat(lastName).isEqualTo("BBB CCC")
        }
    }

    @Test
    fun `address name with number is split into first and last name`() {
        val faireProduct = createFaireProduct()
        val faireOption = faireProduct.options.single()
        shopifyClient.addProduct(
            ShopifyProduct(
                variants = listOf(
                    ShopifyProductVariant(
                        sku = faireOption.brandCode,
                    ),
                ),
            ),
        )

        val address = Address(
            token = "a_address001",
            name = "123 123",
            address1 = "420 Haha St",
            city = "Seattle",
            state = "Washington",
        )

        val brandOrder = brandFaireInternalClient.createOrderWithDefaults(
            InternalBrandOrder(
                items = listOf(
                    InternalOrderItem(
                        productOptionToken = faireOption.token,
                        productToken = faireProduct.token,
                    ),
                ),
                shippingAddress = address,
                billingAddress = address,
                retailerName = "Apple Blossom Flower Shop",
            ),
        )

        brandsPosTester.runFaireBrandPullTasks()
        shopifyIntegrationTester.runPullTasks()

        val shopifyOrder = convertToShopifyOrder(brandOrder.token!!)!!
        with(shopifyOrder.shippingAddress!!) {
            assertThat(firstName).isEqualTo("123")
            assertThat(lastName).isEqualTo("123")
        }
        with(shopifyOrder.billingAddress!!) {
            assertThat(firstName).isEqualTo("123")
            assertThat(lastName).isEqualTo("123")
        }
    }

    @Test
    fun `convert to shopify order with 2 options matching 1 variant`() {
        val shopifyProduct = shopifyClient.addProduct(
            ShopifyProduct(
                title = "Jalebi Fafda",
                variants = listOf(
                    ShopifyProductVariant(
                        title = "Style",
                        option1 = "A",
                    ),
                ),
            ),
        )
        brandsPosTester.runShopifyProductPullTasks()

        val faireProduct = productBuilderProvider.get()
            .setLifecycleState(UNPUBLISHED)
            .setUnitMultiplier(1L)
            .addProductOption(
                productVariants = listOf(ProductVariation(name = "Style", value_ = "A")),
                brandCode = "faire 0",
            ) { lifecycleState = UNPUBLISHED }
            .addProductOption(
                productVariants = listOf(ProductVariation(name = "Style", value_ = "B")),
                brandCode = "faire 1",
            ) { lifecycleState = UNPUBLISHED }
            .build(brandsPosTester.brandToken)
        clock.advance(2, TimeUnit.HOURS)
        brandsPosTester.runFaireBrandPullTasks()

        val variations = shopifyProduct.variants
        brandsPosTester.matchSingle(
            faireProduct.options[0].token!!.toToken(),
            variations[0].id!!.toString(),

            releaseConflictingMatches = true,
        )
        brandsPosTester.matchSingle(
            faireProduct.options[1].token!!.toToken(),
            variations[0].id!!.toString(),

            releaseConflictingMatches = true,
        )

        val order = brandFaireInternalClient.createOrderWithDefaults(
            InternalBrandOrder(
                retailerToken = "r_defaulttoken",
                state = BrandOrder.State.NEW,
                items = listOf(
                    InternalOrderItem(
                        productOptionToken = faireProduct.options[0].token,
                        productToken = faireProduct.token,
                        sku = faireProduct.options[0].brandCode,
                    ),
                    InternalOrderItem(
                        productOptionToken = faireProduct.options[1].token,
                        productToken = faireProduct.token,
                        sku = faireProduct.options[1].brandCode,
                    ),
                ),
            ),
        )
        clock.advance(2, TimeUnit.HOURS)
        brandsPosTester.runFaireBrandPullTasks()

        val shopifyOrder = convertToShopifyOrder(order.token!!)!!
        with(shopifyOrder) {
            val variantLineItems = lineItems.filter { it.quantity != null }
            assertThat(variantLineItems).hasSize(2)
            assertThat(variantLineItems).allMatch { it.variantId == shopifyProduct.variants[0].id }
            // the shopify variant has no skus so we surface the Faire ones
            assertThat(variantLineItems.map { it.sku }).containsExactlyInAnyOrder("faire 0", "faire 1")
        }
    }

    @Test
    fun `converted EUR currency faire order has EUR shopify order currency`() {
        val originalBrandOrderToken = Token.generate<BRAND_ORDER>()
        val faireProduct = createFaireProduct()
        val faireOption = faireProduct.options.single()
        shopifyClient.addProduct(
            product = ShopifyProduct(
                variants = listOf(
                    ShopifyProductVariant(
                        sku = faireOption.brandCode,
                    ),
                ),
            ),
        )
        val brandOrder = brandFaireInternalClient.createOrderWithDefaults(
            brandOrder = InternalBrandOrder(
                originalBrandOrderToken = originalBrandOrderToken.id,
                items = listOf(
                    InternalOrderItem(
                        productOptionToken = faireOption.token,
                        productToken = faireProduct.token,
                    ),
                ),
                brandCurrency = CurrencyUnit.EUR,
            ),
        )

        clock.advance(2, TimeUnit.HOURS)
        brandsPosTester.runFaireBrandPullTasks()
        shopifyIntegrationTester.runPullTasks()

        val shopifyOrder = convertToShopifyOrder(brandOrder.token!!)!!
        assertThat(shopifyOrder.currency).isEqualTo(brandOrder.brandCurrency.toString())
    }

    @Test
    fun `converted EUR Faire order includes commission`() {
        val faireProduct = createFaireProduct()
        val faireOption = faireProduct.options.single()
        shopifyClient.addProduct(
            product = ShopifyProduct(
                variants = listOf(
                    ShopifyProductVariant(
                        sku = faireOption.brandCode,
                    ),
                ),
            ),
        )
        val requestedShipInstant = clock.currentInstant().plus(2, ChronoUnit.DAYS)
        val brandOrder = brandFaireInternalClient.createOrderWithDefaults(
            brandOrder = InternalBrandOrder(
                retailerName = "Hebert Candies",
                requestedShipDate = requestedShipInstant.toEpochMilli(),
                items = listOf(
                    InternalOrderItem(
                        productOptionToken = faireOption.token,
                        productToken = faireProduct.token,
                        brandPriceCents = 200_00L,
                    ),
                ),
                brandCurrency = CurrencyUnit.EUR,
                commission = InternalBrandOrder.InternalCommission(
                    amount = moneyOf(10_00L, CurrencyUnit.EUR),
                    bps = 5_00,
                ),
                payoutFee = InternalBrandOrder.InternalPayoutFee(
                    amount = moneyOf(1_30L, CurrencyUnit.EUR),
                    bps = 3_00,
                ),
            ),
        )

        clock.advance(2, TimeUnit.HOURS)
        brandsPosTester.runFaireBrandPullTasks()
        shopifyIntegrationTester.runPullTasks()

        val shopifyOrder = convertToShopifyOrder(brandOrder.token!!)!!
        with(shopifyOrder) {
            assertThat(lineItems).hasSize(1)
            assertThat(noteAttributes).containsExactly(
                NoteAttribute("Store name", "Hebert Candies"),
                NoteAttribute("Faire order number", "#${brandOrder.token!!.toToken<BRAND_ORDER>().forCustomer()}"),
                NoteAttribute("Requested ship date", requestedShipInstant.toLongDate()),
                // TODO: test formatting by changing country/language in Shopify
                NoteAttribute("Faire commission", "-€10.00 (5.0%)"),
                NoteAttribute("Faire payment processing fee", "-€1.30 (3.0%)"),
            )
        }

        setBrandSettingToShowCommissionAsLineItem()

        val shopifyOrder2 = convertToShopifyOrder(brandOrder.token!!)!!
        with(shopifyOrder2) {
            assertThat(lineItems).hasSize(3)
            // commission as the 2nd line item
            assertThat(lineItems[1]).assertCommissionShopifyLineItem(
                expectedPropertyValue = "5.0%",
                expectedPrice = -10.0,
            )
            // payout fee as the 3rd line item
            assertThat(lineItems[2]).assertPayoutFeeShopifyLineItem(
                expectedPropertyValue = "3.0%",
                expectedPrice = -1.30,
            )
            assertThat(noteAttributes).containsExactly(
                NoteAttribute("Store name", "Hebert Candies"),
                NoteAttribute("Faire order number", "#${brandOrder.token!!.toToken<BRAND_ORDER>().forCustomer()}"),
                NoteAttribute("Requested ship date", requestedShipInstant.toLongDate()),
            )
        }
    }

    @Test
    fun `display commission base if it's non-0 and payout fee`() {
        val faireProduct = createFaireProduct()
        val faireOption = faireProduct.options.single()
        shopifyClient.addProduct(
            product = ShopifyProduct(
                variants = listOf(
                    ShopifyProductVariant(
                        sku = faireOption.brandCode,
                    ),
                ),
            ),
        )
        val requestedShipInstant = clock.currentInstant().plus(2, ChronoUnit.DAYS)
        val brandOrder = brandFaireInternalClient.createOrderWithDefaults(
            brandOrder = InternalBrandOrder(
                retailerName = "Hebert Candies",
                requestedShipDate = requestedShipInstant.toEpochMilli(),
                items = listOf(
                    InternalOrderItem(
                        productOptionToken = faireOption.token,
                        productToken = faireProduct.token,
                        brandPriceCents = 100_00L,
                    ),
                ),
                brandCurrency = CurrencyUnit.EUR,
                commission = InternalBrandOrder.InternalCommission(
                    amount = moneyOf(10_00L, CurrencyUnit.EUR),
                    bps = 5_00,
                    amountBase = moneyOf(5_00L, CurrencyUnit.EUR),
                ),
                payoutFee = InternalBrandOrder.InternalPayoutFee(
                    amount = moneyOf(1_30L, CurrencyUnit.EUR),
                    bps = 3_00,
                    amountBase = moneyOf(30L, CurrencyUnit.EUR),
                ),
            ),
        )

        clock.advance(2, TimeUnit.HOURS)
        brandsPosTester.runFaireBrandPullTasks()
        shopifyIntegrationTester.runPullTasks()

        with(convertToShopifyOrder(brandOrder.token!!)!!) {
            assertThat(noteAttributes[3]).isEqualTo(
                NoteAttribute(
                    "Faire commission",
                    "-€10.00 (5.0% + €5.00 new customer fee)",
                ),
            )
            assertThat(noteAttributes[4]).isEqualTo(NoteAttribute("Faire payment processing fee", "-€1.30 (3.0% + €0.30)"))
        }

        setBrandSettingToShowCommissionAsLineItem()

        val shopifyOrder2 = convertToShopifyOrder(brandOrder.token!!)!!
        with(shopifyOrder2) {
            assertThat(lineItems).hasSize(3)
            // commission as the 2nd line item
            assertThat(lineItems[1]).assertCommissionShopifyLineItem(
                expectedPropertyValue = "5.0% + €5.00 new customer fee",
                expectedPrice = -10.0,
            )
            // payout fee as the 3rd line item
            assertThat(lineItems[2]).assertPayoutFeeShopifyLineItem(
                expectedPropertyValue = "3.0% + €0.30",
                expectedPrice = -1.30,
            )
        }
    }

    @Test
    fun `adjust commission base if order total is negative - with payout fee`() {
        val faireProduct = createFaireProduct()
        val faireOption = faireProduct.options.single()
        shopifyClient.addProduct(
            product = ShopifyProduct(
                variants = listOf(
                    ShopifyProductVariant(
                        sku = faireOption.brandCode,
                    ),
                ),
            ),
        )
        val requestedShipInstant = clock.currentInstant().plus(2, ChronoUnit.DAYS)
        val brandOrder = brandFaireInternalClient.createOrderWithDefaults(
            brandOrder = InternalBrandOrder(
                retailerName = "Hebert Candies",
                requestedShipDate = requestedShipInstant.toEpochMilli(),
                items = listOf(
                    InternalOrderItem(
                        productOptionToken = faireOption.token,
                        productToken = faireProduct.token,
                        brandPriceCents = 10_00L,
                    ),
                ),
                brandCurrency = CurrencyUnit.EUR,
                commission = InternalBrandOrder.InternalCommission(
                    amount = moneyOf(11_50L, CurrencyUnit.EUR),
                    bps = 15_00,
                    amountBase = moneyOf(10_00L, CurrencyUnit.EUR),
                ),
                payoutFee = InternalBrandOrder.InternalPayoutFee(
                    amount = moneyOf(60L, CurrencyUnit.EUR),
                    bps = 3_00,
                    amountBase = moneyOf(30L, CurrencyUnit.EUR),
                ),
            ),
        )

        clock.advance(2, TimeUnit.HOURS)
        brandsPosTester.runFaireBrandPullTasks()
        shopifyIntegrationTester.runPullTasks()
        setBrandSettingToShowCommissionAsLineItem()

        val shopifyOrder = convertToShopifyOrder(brandOrder.token!!)!!
        with(shopifyOrder) {
            assertThat(lineItems).hasSize(3)
            // commission as the 2nd line item
            // total line items price would have been: 10 - 1.5 - 10 - 0.6 = -2.1
            // We should adjust commission base to 10 - 2.1 = 7.9, thus total commission = 7.9 + 1.5 = 9.4
            assertThat(lineItems[1]).assertCommissionShopifyLineItem(
                expectedPropertyValue = "15.0% + €7.90 new customer fee",
                expectedPrice = -9.4,
            )
            // payout fee as the 3rd line item
            assertThat(lineItems[2]).assertPayoutFeeShopifyLineItem(
                expectedPropertyValue = "3.0% + €0.30",
                expectedPrice = -0.6,
            )
        }
    }

    @Test
    fun `adjust commission base if order total is negative - without payout fee`() {
        val faireProduct = createFaireProduct()
        val faireOption = faireProduct.options.single()
        shopifyClient.addProduct(
            product = ShopifyProduct(
                variants = listOf(
                    ShopifyProductVariant(
                        sku = faireOption.brandCode,
                    ),
                ),
            ),
        )
        val requestedShipInstant = clock.currentInstant().plus(2, ChronoUnit.DAYS)
        val brandOrder = brandFaireInternalClient.createOrderWithDefaults(
            brandOrder = InternalBrandOrder(
                retailerName = "Hebert Candies",
                requestedShipDate = requestedShipInstant.toEpochMilli(),
                items = listOf(
                    InternalOrderItem(
                        productOptionToken = faireOption.token,
                        productToken = faireProduct.token,
                        brandPriceCents = 10_00L,
                    ),
                ),
                brandCurrency = CurrencyUnit.EUR,
                commission = InternalBrandOrder.InternalCommission(
                    amount = moneyOf(11_50L, CurrencyUnit.EUR),
                    bps = 15_00,
                    amountBase = moneyOf(10_00L, CurrencyUnit.EUR),
                ),
            ),
        )

        clock.advance(2, TimeUnit.HOURS)
        brandsPosTester.runFaireBrandPullTasks()
        shopifyIntegrationTester.runPullTasks()
        setBrandSettingToShowCommissionAsLineItem()

        val shopifyOrder = convertToShopifyOrder(brandOrder.token!!)!!
        with(shopifyOrder) {
            assertThat(lineItems).hasSize(2)
            // commission as the 2nd line item
            // total line items price would have been: 10 - 1.5 - 10 = -1.5
            // We should adjust commission base to 10 - 1.5 = 8.5, thus total commission = 8.5 + 1.5 = 10
            assertThat(lineItems[1]).assertCommissionShopifyLineItem(
                expectedPropertyValue = "15.0% + €8.50 new customer fee",
                expectedPrice = -10.0,
            )
        }
    }

    @Test
    fun `adjust payout fee base if order total is negative`() {
        val faireProduct = createFaireProduct()
        val faireOption = faireProduct.options.single()
        shopifyClient.addProduct(
            product = ShopifyProduct(
                variants = listOf(
                    ShopifyProductVariant(
                        sku = faireOption.brandCode,
                    ),
                ),
            ),
        )
        val requestedShipInstant = clock.currentInstant().plus(2, ChronoUnit.DAYS)
        val brandOrder = brandFaireInternalClient.createOrderWithDefaults(
            brandOrder = InternalBrandOrder(
                retailerName = "Hebert Candies",
                requestedShipDate = requestedShipInstant.toEpochMilli(),
                items = listOf(
                    InternalOrderItem(
                        productOptionToken = faireOption.token,
                        productToken = faireProduct.token,
                        brandPriceCents = 20L,
                    ),
                ),
                brandCurrency = CurrencyUnit.EUR,
                payoutFee = InternalBrandOrder.InternalPayoutFee(
                    amount = moneyOf(31L, CurrencyUnit.EUR),
                    bps = 3_00,
                    amountBase = moneyOf(30L, CurrencyUnit.EUR),
                ),
            ),
        )

        clock.advance(2, TimeUnit.HOURS)
        brandsPosTester.runFaireBrandPullTasks()
        shopifyIntegrationTester.runPullTasks()
        setBrandSettingToShowCommissionAsLineItem()

        val shopifyOrder = convertToShopifyOrder(brandOrder.token!!)!!
        with(shopifyOrder) {
            assertThat(lineItems).hasSize(2)
            // payout fee as the 2nd line item
            // total line items price would have been: 0.2 - 0.31 = -0.11
            // We should adjust payout fee base to -0.11 + 0.3 = 0.19
            assertThat(lineItems[1]).assertPayoutFeeShopifyLineItem(
                expectedPropertyValue = "3.0% + €0.19",
                expectedPrice = -0.2,
            )
        }
    }

    @Test
    fun `adjust commission base and payout fee base if order total is negative`() {
        val faireProduct = createFaireProduct()
        val faireOption = faireProduct.options.single()
        shopifyClient.addProduct(
            product = ShopifyProduct(
                variants = listOf(
                    ShopifyProductVariant(
                        sku = faireOption.brandCode,
                    ),
                ),
            ),
        )
        val requestedShipInstant = clock.currentInstant().plus(2, ChronoUnit.DAYS)
        val brandOrder = brandFaireInternalClient.createOrderWithDefaults(
            brandOrder = InternalBrandOrder(
                retailerName = "Hebert Candies",
                requestedShipDate = requestedShipInstant.toEpochMilli(),
                items = listOf(
                    InternalOrderItem(
                        productOptionToken = faireOption.token,
                        productToken = faireProduct.token,
                        brandPriceCents = 20L,
                    ),
                ),
                brandCurrency = CurrencyUnit.EUR,
                commission = InternalBrandOrder.InternalCommission(
                    amount = moneyOf(10_03L, CurrencyUnit.EUR),
                    bps = 15_00,
                    amountBase = moneyOf(10_00L, CurrencyUnit.EUR),
                ),
                payoutFee = InternalBrandOrder.InternalPayoutFee(
                    amount = moneyOf(31L, CurrencyUnit.EUR),
                    bps = 3_00,
                    amountBase = moneyOf(30L, CurrencyUnit.EUR),
                ),
            ),
        )

        clock.advance(2, TimeUnit.HOURS)
        brandsPosTester.runFaireBrandPullTasks()
        shopifyIntegrationTester.runPullTasks()
        setBrandSettingToShowCommissionAsLineItem()

        val shopifyOrder = convertToShopifyOrder(brandOrder.token!!)!!
        with(shopifyOrder) {
            assertThat(lineItems).hasSize(3)
            // commission as the 2nd line item
            // total line items price would have been: 0.2 - 0.2 x 0.15 - 10 - 0.31 = -10.14
            // We should adjust commission base to 0 and payout fee base to -10.14 + 10 + 0.3 = 0.16
            assertThat(lineItems[1]).assertCommissionShopifyLineItem(
                expectedPropertyValue = "15.0%",
                expectedPrice = -0.03,
            )
            // payout fee as the 3rd line item
            assertThat(lineItems[2]).assertPayoutFeeShopifyLineItem(
                expectedPropertyValue = "3.0% + €0.16",
                expectedPrice = -0.17,
            )
        }
    }

    @Test
    fun `does not convert brand orders when total price is less than 0 even after considering commission base and payout fee base adjustment`() {
        val faireProduct = createFaireProduct()
        val faireOption = faireProduct.options.single()
        shopifyClient.addProduct(
            product = ShopifyProduct(
                variants = listOf(
                    ShopifyProductVariant(
                        sku = faireOption.brandCode,
                    ),
                ),
            ),
        )
        val requestedShipInstant = clock.currentInstant().plus(2, ChronoUnit.DAYS)
        val brandOrder = brandFaireInternalClient.createOrderWithDefaults(
            brandOrder = InternalBrandOrder(
                retailerName = "Hebert Candies",
                requestedShipDate = requestedShipInstant.toEpochMilli(),
                items = listOf(
                    InternalOrderItem(
                        productOptionToken = faireOption.token,
                        productToken = faireProduct.token,
                        brandPriceCents = 20L,
                    ),
                ),
                brandCurrency = CurrencyUnit.EUR,
                commission = InternalBrandOrder.InternalCommission(
                    amount = moneyOf(10_03L, CurrencyUnit.EUR),
                    bps = 15_00,
                    amountBase = moneyOf(10_00L, CurrencyUnit.EUR),
                ),
                payoutFee = InternalBrandOrder.InternalPayoutFee(
                    amount = moneyOf(31L, CurrencyUnit.EUR),
                    bps = 3_00,
                    amountBase = moneyOf(10L, CurrencyUnit.EUR),
                ),
            ),
        )

        clock.advance(2, TimeUnit.HOURS)
        brandsPosTester.runFaireBrandPullTasks()
        shopifyIntegrationTester.runPullTasks()
        setBrandSettingToShowCommissionAsLineItem()

        // total line items price would have been: 0.2 - 0.2 x 0.15 - 10 - 0.31 = -10.14
        // even adjusting commission base and payout fee base to 0, the total line items price is still negative
        assertThat(convertToShopifyOrder(brandOrder.token!!)).isNull()
        val errorMessages = TestErrorAppender.takeEntries()
        assertThat(errorMessages[0].message)
            .isEqualTo("Cannot convert ${brandOrder.token!!} - Total price after discounts must be non-negative")
    }

    @Test
    fun `removes emoji components from names`() {
        val faireProduct = createFaireProduct()
        val faireOption = faireProduct.options.single()
        shopifyClient.addProduct(
            product = ShopifyProduct(
                variants = listOf(
                    ShopifyProductVariant(
                        sku = faireOption.brandCode,
                    ),
                ),
            ),
        )
        val requestedShipInstant = clock.currentInstant().plus(2, ChronoUnit.DAYS)
        val brandOrder = brandFaireInternalClient.createOrderWithDefaults(
            brandOrder = InternalBrandOrder(
                retailerName = "Best company ever! \uFE0F",
                shippingAddress = Address(
                    token = "a_address001",
                    name = "John Shipping \uFE0F",
                    address1 = "420 Haha St",
                    city = "Seattle",
                    state = "Washington",
                ),
                billingAddress = Address(
                    token = "a_address007",
                    name = "Dhananjay\u200D",
                    address1 = "420 Haha St",
                    city = "Seattle",
                    state = "Washington",
                ),
                requestedShipDate = requestedShipInstant.toEpochMilli(),
                items = listOf(
                    InternalOrderItem(
                        productOptionToken = faireOption.token,
                        productToken = faireProduct.token,
                    ),
                ),
                customer = InternalBrandOrder.Customer(
                    firstName = "Dhananjay",
                    lastName = "Nakrani\u20E3",
                    email = "test@email.com",
                    phoneNumber = "+1 905-999-2244",
                ),
                brandCurrency = CurrencyUnit.USD,
            ),
        )

        clock.advance(2, TimeUnit.HOURS)
        brandsPosTester.runFaireBrandPullTasks()
        shopifyIntegrationTester.runPullTasks()

        val shopifyOrder = convertToShopifyOrder(brandOrder.token!!)!!
        with(shopifyOrder) {
            assertThat(billingAddress!!.firstName).isEqualTo("Dhananjay")
            assertThat(billingAddress!!.lastName).isEqualTo("Faire")
            assertThat(billingAddress!!.company).isEqualTo("Best company ever!")
            assertThat(shippingAddress!!.firstName).isEqualTo("John")
            assertThat(shippingAddress!!.lastName).isEqualTo("Shipping")
            assertThat(shippingAddress!!.company).isEqualTo("Best company ever!")
            assertThat(customer!!.firstName).isEqualTo("Dhananjay")
            assertThat(customer!!.lastName).isEqualTo("Nakrani")
        }
    }

    @Test
    fun `removes emojis from customer names in orders`() {
        val faireProduct = createFaireProduct()
        val faireOption = faireProduct.options.single()
        shopifyClient.addProduct(
            product = ShopifyProduct(
                variants = listOf(
                    ShopifyProductVariant(
                        sku = faireOption.brandCode,
                    ),
                ),
            ),
        )
        val requestedShipInstant = clock.currentInstant().plus(2, ChronoUnit.DAYS)
        val brandOrder = brandFaireInternalClient.createOrderWithDefaults(
            brandOrder = InternalBrandOrder(
                retailerName = "Hebert Candies 😫",
                shippingAddress = Address(
                    token = "a_address001",
                    name = "Jay Nakrani's Shipping Shop \uD83C\uDF7B",
                    address1 = "420 Haha St",
                    city = "Seattle",
                    state = "Washington",
                ),
                billingAddress = Address(
                    token = "a_address007",
                    name = "Jay Nakrani's Billing Shop \uD83C\uDF7B",
                    address1 = "420 Haha St",
                    city = "Seattle",
                    state = "Washington",
                ),
                requestedShipDate = requestedShipInstant.toEpochMilli(),
                items = listOf(
                    InternalOrderItem(
                        productOptionToken = faireOption.token,
                        productToken = faireProduct.token,
                    ),
                ),
                customer = InternalBrandOrder.Customer("Dhananjay 😭", "Nakrani 🙃"),
                brandCurrency = CurrencyUnit.EUR,
                commission = InternalBrandOrder.InternalCommission(
                    amount = moneyOf(10_00L, CurrencyUnit.EUR),
                    bps = 5_00,
                ),
            ),
        )

        clock.advance(2, TimeUnit.HOURS)
        brandsPosTester.runFaireBrandPullTasks()
        shopifyIntegrationTester.runPullTasks()

        val shopifyOrder = convertToShopifyOrder(brandOrder.token!!)!!
        with(shopifyOrder) {
            assertThat(billingAddress!!.firstName).isEqualTo("Jay")
            assertThat(billingAddress!!.lastName).isEqualTo("Nakrani's Billing Shop")
            assertThat(billingAddress!!.company).isEqualTo("Hebert Candies")
            assertThat(shippingAddress!!.firstName).isEqualTo("Jay")
            assertThat(shippingAddress!!.lastName).isEqualTo("Nakrani's Shipping Shop")
            assertThat(shippingAddress!!.company).isEqualTo("Hebert Candies")
            assertThat(customer!!.firstName).isEqualTo("Dhananjay")
            assertThat(customer!!.lastName).isEqualTo("Nakrani")
        }
    }

    @Test
    fun `does not convert brand orders when total price is less than 0`() {
        val faireProduct = createFaireProduct()
        val faireOption = faireProduct.options.single()
        shopifyClient.addProduct(
            product = ShopifyProduct(
                variants = listOf(
                    ShopifyProductVariant(
                        sku = faireOption.brandCode,
                    ),
                ),
            ),
        )
        val requestedShipInstant = clock.currentInstant().plus(2, ChronoUnit.DAYS)
        val brandOrder = brandFaireInternalClient.createOrderWithDefaults(
            brandOrder = InternalBrandOrder(
                retailerName = "Hebert Candies",
                requestedShipDate = requestedShipInstant.toEpochMilli(),
                items = listOf(
                    InternalOrderItem(
                        productOptionToken = faireOption.token,
                        productToken = faireProduct.token,
                        brandPriceCents = -10L,
                    ),
                ),
                brandCurrency = CurrencyUnit.EUR,
                commission = InternalBrandOrder.InternalCommission(
                    amount = moneyOf(20L, CurrencyUnit.EUR),
                    bps = 5_00,
                ),
            ),
        )

        clock.advance(2, TimeUnit.HOURS)
        brandsPosTester.runFaireBrandPullTasks()
        shopifyIntegrationTester.runPullTasks()

        val shopifyOrder = convertToShopifyOrder(brandOrder.token!!)
        assertThat(shopifyOrder).isNull()
        val errorMessages = TestErrorAppender.takeEntries()
        assertThat(errorMessages[0].message)
            .isEqualTo("Cannot convert ${brandOrder.token!!} - Total price after discounts must be non-negative")
    }

    @Test
    fun `converts order with total of zero`() {
        val faireProduct = createFaireProduct()
        val faireOption = faireProduct.options.single()
        shopifyClient.addProduct(
            product = ShopifyProduct(
                variants = listOf(
                    ShopifyProductVariant(
                        sku = faireOption.brandCode,
                    ),
                ),
            ),
        )
        val requestedShipInstant = clock.currentInstant().plus(2, ChronoUnit.DAYS)
        val brandOrder = brandFaireInternalClient.createOrderWithDefaults(
            brandOrder = InternalBrandOrder(
                retailerName = "Hebert Candies",
                requestedShipDate = requestedShipInstant.toEpochMilli(),
                items = listOf(
                    InternalOrderItem(
                        productOptionToken = faireOption.token,
                        productToken = faireProduct.token,
                        brandPriceCents = 0L,
                    ),
                ),
                brandCurrency = CurrencyUnit.EUR,
                commission = InternalBrandOrder.InternalCommission(
                    amount = moneyOf(0L, CurrencyUnit.EUR),
                    bps = 15_00,
                ),
            ),
        )

        clock.advance(2, TimeUnit.HOURS)
        brandsPosTester.runFaireBrandPullTasks()
        shopifyIntegrationTester.runPullTasks()

        convertToShopifyOrder(brandOrder.token!!)
    }

    @Test
    fun `converts preorder`() {
        val testProducts = brandShopifyIntegrationTestHelper.seedSkuMatchedProducts(
            brandsPosTester = brandsPosTester,
            numberOfProductPairs = 1,
            numberOfOptionPairsPerProduct = 1,
        )
        val faireProduct = testProducts.faireProducts.single()
        val originalPreorderShipDate = clock.currentInstant().plus(2, ChronoUnit.DAYS)

        val brandOrder = brandFaireInternalClient.createOrderWithDefaults(
            brandOrder = InternalBrandOrder(
                retailerName = "Hebert Candies",
                requestedShipDate = originalPreorderShipDate.toEpochMilli(),
                isPreorder = true,
                items = listOf(
                    InternalOrderItem(
                        productOptionToken = faireProduct.options.single().token,
                        productToken = faireProduct.token,
                        brandPriceCents = 10L,
                    ),
                ),
                brandCurrency = CurrencyUnit.USD,
                commission = InternalBrandOrder.InternalCommission(
                    amount = moneyOf(10L, CurrencyUnit.USD),
                    bps = 15_00,
                ),
            ),
        )

        clock.advance(2, TimeUnit.HOURS)
        brandsPosTester.runFaireBrandPullTasks()
        shopifyIntegrationTester.runPullTasks()

        val shopifyOrder = convertToShopifyOrder(brandOrder.token!!)!!
        assertThat(shopifyOrder.noteAttributes).contains(
            NoteAttribute(
                name = "Requested ship date",
                value_ = originalPreorderShipDate.toLongDate(),
            ),
        )
    }

    @Test
    fun `discount line item shippable flags depend on ENABLE_NON_SHIPPABLE_SHOPIFY_DISCOUNT_LINE_ITEM_260528`() {
        val testProducts = brandShopifyIntegrationTestHelper.seedSkuMatchedProducts(
            brandsPosTester = brandsPosTester,
            numberOfProductPairs = 1,
            numberOfOptionPairsPerProduct = 1,
        )
        val faireProduct = testProducts.faireProducts.single()

        val brandOrder = brandFaireInternalClient.createOrderWithDefaults(
            brandOrder = InternalBrandOrder(
                retailerName = "Hebert Candies",
                requestedShipDate = clock.currentInstant().plus(10, ChronoUnit.DAYS).toEpochMilli(),
                items = listOf(
                    InternalOrderItem(
                        productOptionToken = faireProduct.options.single().token,
                        productToken = faireProduct.token,
                        brandPriceCents = 10L,
                        discounts = listOf(
                            InternalBrandDiscount(
                                token = Token.generate<BRAND_DISCOUNT>().id,
                                type = InternalBrandDiscount.DiscountType.PERCENTAGE,
                                bps = 10_00L,
                            ),
                        ),
                    ),
                ),
                brandCurrency = CurrencyUnit.USD,
                commission = InternalBrandOrder.InternalCommission(
                    amount = moneyOf(10L, CurrencyUnit.USD),
                    bps = 15_00,
                ),
            ),
        )

        clock.advance(2, TimeUnit.HOURS)
        brandsPosTester.runFaireBrandPullTasks()
        shopifyIntegrationTester.runPullTasks()

        // Item level discount exists by default if not disabled for this brand. defaultTestValue for
        // ENABLE_NON_SHIPPABLE_SHOPIFY_DISCOUNT_LINE_ITEM_260528 is true, so by default the discount
        // line item is marked non-shippable / non-taxable / not_eligible for fulfillment so that 3PL
        // fulfillment services don't try to fulfill it (it has no product/variant behind it).
        val shopifyOrder1 = convertToShopifyOrder(brandOrder.token!!)!!
        assertThat(shopifyOrder1.lineItems.map { it.title }).contains("Shopify Product 0 -10%")

        val nonShippableDiscount = shopifyOrder1.lineItems.single { it.title == "Shopify Product 0 -10%" }
        assertThat(nonShippableDiscount.requiresShipping).isFalse()
        assertThat(nonShippableDiscount.taxable).isFalse()
        assertThat(nonShippableDiscount.fulfillmentStatus).isEqualTo(ShopifyLineItem.FulfillmentStatus.not_eligible)
        assertThat(nonShippableDiscount.sku).isEqualTo("FAIRE-DISCOUNT")

        // When ENABLE_NON_SHIPPABLE_SHOPIFY_DISCOUNT_LINE_ITEM_260528 is OFF (the production default at
        // time of writing), the discount line item retains the legacy shape with none of the flags set.
        settingsMutator.writeSingleValue(ENABLE_NON_SHIPPABLE_SHOPIFY_DISCOUNT_LINE_ITEM_260528, false)

        val shopifyOrderLegacy = convertToShopifyOrder(brandOrder.token!!)!!
        val legacyDiscount = shopifyOrderLegacy.lineItems.single { it.title == "Shopify Product 0 -10%" }
        assertThat(legacyDiscount.requiresShipping).isNull()
        assertThat(legacyDiscount.taxable).isNull()
        assertThat(legacyDiscount.fulfillmentStatus).isNull()
        assertThat(legacyDiscount.sku).isNull()
    }

    @Test
    fun `convert order with multiple product level promotions`() {
        val testProducts = brandShopifyIntegrationTestHelper.seedSkuMatchedProducts(
            brandsPosTester = brandsPosTester,
            numberOfProductPairs = 2,
            numberOfOptionPairsPerProduct = 2,
        )

        val faireProduct1 = testProducts.faireProducts[0]
        val faireProduct2 = testProducts.faireProducts[1]

        val item1Price = 4450L
        val item1Quantity = 4L
        val item1DiscountBps = 3300L

        val item2Price = 8500L
        val item2Quantity = 2L

        val item3Price = 1009L
        val item3Quantity = 3L
        val item3DiscountBps = 9000L

        val brandOrder = brandFaireInternalClient.createOrderWithDefaults(
            InternalBrandOrder(
                items = listOf(
                    InternalOrderItem(
                        brandPriceCents = item1Price,
                        quantity = item1Quantity,
                        productToken = faireProduct1.token,
                        productOptionToken = faireProduct1.options[0].token,
                        discounts = listOf(buildPercentageBrandDiscount(item1DiscountBps)),
                    ),
                    InternalOrderItem(
                        brandPriceCents = item2Price,
                        quantity = item2Quantity,
                        productToken = faireProduct2.token,
                        productOptionToken = faireProduct2.options[0].token,
                    ),
                    InternalOrderItem(
                        brandPriceCents = item3Price,
                        quantity = item3Quantity,
                        productToken = faireProduct2.token,
                        productOptionToken = faireProduct2.options[1].token,
                        discounts = listOf(buildPercentageBrandDiscount(item3DiscountBps)),
                    ),
                ),
                processingAt = clock.currentTimeMillis(),
            ),
        )

        clock.advance(2, TimeUnit.HOURS)
        brandsPosTester.runFaireBrandPullTasks()
        shopifyIntegrationTester.runPullTasks()

        val shopifyOrder = convertToShopifyOrder(brandOrder.token!!)!!
        val (orderLineItems, discountLineItems) = shopifyOrder.lineItems.partition { it.price!! > 0.0 }

        assertThat(shopifyOrder.lineItems.map { it.title }).containsExactly(
            "Shopify Product 0",
            "Shopify Product 0 -33%",
            "Shopify Product 1",
            "Shopify Product 1",
            "Shopify Product 1 -90%",
        )

        val shopifyProduct1Variants = testProducts.shopifyProducts[0].variants
        val shopifyProduct2Variants = testProducts.shopifyProducts[1].variants
        assertThat(shopifyOrder.lineItems.map { it.variantTitle }).containsExactly(
            shopifyProduct1Variants[0].title,
            shopifyProduct1Variants[0].title,
            shopifyProduct2Variants[0].title,
            shopifyProduct2Variants[1].title,
            shopifyProduct2Variants[1].title,
        )

        // SKU on the synthesised discount line items is FAIRE-DISCOUNT because the
        // ENABLE_NON_SHIPPABLE_SHOPIFY_DISCOUNT_LINE_ITEM_260528 setting's defaultTestValue is true.
        assertThat(shopifyOrder.lineItems.map { it.sku }).containsExactly(
            faireProduct1.options[0].brandCode,
            "FAIRE-DISCOUNT",
            faireProduct2.options[0].brandCode,
            faireProduct2.options[1].brandCode,
            "FAIRE-DISCOUNT",
        )

        // Every discount line item must be non-shippable / not_eligible / non-taxable so that 3PL fulfillment
        // services don't try to fulfill them (they have no product/variant behind them).
        assertThat(discountLineItems).allSatisfy { discountLine ->
            assertThat(discountLine.requiresShipping).isFalse()
            assertThat(discountLine.taxable).isFalse()
            assertThat(discountLine.fulfillmentStatus).isEqualTo(ShopifyLineItem.FulfillmentStatus.not_eligible)
            assertThat(discountLine.sku).isEqualTo("FAIRE-DISCOUNT")
        }

        val item1ShopifyPrice = item1Price.toDouble() / 100.0
        val item1ShopifyDiscount =
            round(-item1Price.toDouble() / 100.0 * item1DiscountBps.toDouble() * item1Quantity / 100.0) / 100.0
        val item2ShopifyPrice = item2Price.toDouble() / 100.0
        val item3ShopifyPrice = item3Price.toDouble() / 100.0
        val item3ShopifyDiscount =
            round(-item3Price.toDouble() / 100.0 * item3DiscountBps.toDouble() * item3Quantity / 100.0) / 100.0

        val item1ShopifyTotalPrice = item1Quantity * item1ShopifyPrice + item1ShopifyDiscount
        val item2ShopifyTotalPrice = item2Quantity * item2ShopifyPrice
        val item3ShopifyTotalPrice = item3Quantity * item3ShopifyPrice + item3ShopifyDiscount

        assertThat(orderLineItems.map { it.price }).containsExactly(
            item1ShopifyPrice,
            item2ShopifyPrice,
            item3ShopifyPrice,
        )
        assertThat(discountLineItems.map { it.price }).containsExactly(
            item1ShopifyDiscount,
            item3ShopifyDiscount,
        )

        assertThat(orderLineItems.map { it.quantity }).containsExactly(
            item1Quantity,
            item2Quantity,
            item3Quantity,
        )
        assertThat(discountLineItems.map { it.quantity }).containsOnly(1)

        assertThat(shopifyOrder.totalLineItemsPrice).isEqualTo(
            MoneyUtils.convertCentsToDollars(
                MoneyUtils.convertDollarsToCents(item1ShopifyTotalPrice)
                    + MoneyUtils.convertDollarsToCents(item2ShopifyTotalPrice)
                    + MoneyUtils.convertDollarsToCents(item3ShopifyTotalPrice),
            ).toString(),
        )
    }

    @Test
    fun `converting Faire order to Shopify order uses default discount code when one is not set on Faire order`() {
        val faireProduct = brandShopifyIntegrationTestHelper.seedSkuMatchedProducts(
            brandsPosTester = brandsPosTester,
            numberOfProductPairs = 1,
            numberOfOptionPairsPerProduct = 1,
        ).faireProducts.single()

        val brandOrder = brandFaireInternalClient.createOrderWithDefaults(
            InternalBrandOrder(
                items = listOf(
                    InternalOrderItem(
                        brandPriceCents = 50_00L,
                        quantity = 1,
                        productToken = faireProduct.token,
                        productOptionToken = faireProduct.options.single().token,
                    ),
                ),
                processingAt = clock.currentTimeMillis(),
                discounts = listOf(
                    InternalBrandDiscount(
                        token = Token.generate<BRAND_DISCOUNT>().id,
                        code = null,
                        type = InternalBrandDiscount.DiscountType.FLAT_AMOUNT,
                        amount = moneyOf(42_00L, CurrencyUnit.USD),
                        bps = 0,
                        includesFreeShipping = false,
                    ),
                    InternalBrandDiscount(
                        token = Token.generate<BRAND_DISCOUNT>().id,
                        code = null,
                        type = InternalBrandDiscount.DiscountType.PERCENTAGE,
                        amount = moneyOf(0, CurrencyUnit.USD),
                        bps = 10_00,
                        includesFreeShipping = false,
                    ),
                ),
            ),
        )
        clock.advance(2, TimeUnit.HOURS)
        brandsPosTester.runFaireBrandPullTasks()
        shopifyIntegrationTester.runPullTasks()

        val shopifyOrder = convertToShopifyOrder(brandOrder.token!!)!!
        assertThat(shopifyOrder.discountCodes.single()).isEqualTo(
            ShopifyOrder.DiscountCode(
                code = ConversionConstants.DEFAULT_DISCOUNT_CODE + ", " + ConversionConstants.DEFAULT_DISCOUNT_CODE,
                type = ShopifyOrder.DiscountCode.Type.fixed_amount,
                amount = "47.00",
            ),
        )
    }

    @Test
    fun `convert to shopify order with correct matches for unmatched pos product option`() {
        val testProducts = brandShopifyIntegrationTestHelper.seedSkuMatchedProducts(
            brandsPosTester = brandsPosTester,
            numberOfProductPairs = 1,
            numberOfOptionPairsPerProduct = 1,
        )
        val faireProduct = testProducts.faireProducts.single()
        val shopifyProduct = testProducts.shopifyProducts.single()

        shopifyWebhookService.toggleWebhooks(true)
        shopifyClient.unlistProduct(shopifyProduct.id!!)
        shopifyWebhookService.flushWebhookQueue()
        shopifyWebhookService.toggleWebhooks(false)

        val brandOrder = brandFaireInternalClient.createOrderWithDefaults(
            brandOrder = InternalBrandOrder(
                items = listOf(
                    InternalOrderItem(
                        brandPriceCents = 10_00L,
                        quantity = 1,
                        productToken = faireProduct.token,
                        productOptionToken = faireProduct.options.single().token,
                        productName = faireProduct.name,
                        productOptionName = faireProduct.options.single().name,
                    ),
                ),
            ),
        )
        clock.advance(2, TimeUnit.HOURS)
        brandsPosTester.runFaireBrandPullTasks()
        shopifyIntegrationTester.runPullTasks()

        val shopifyOrder = convertToShopifyOrder(brandOrder.token!!)!!

        assertThat(shopifyOrder.lineItems).hasSize(1)
        with(shopifyOrder.lineItems.single()) {
            assertThat(title).isEqualTo(faireProduct.name)
            assertThat(variantTitle).isEqualTo(faireProduct.options.single().name)
        }
    }

    @Test
    fun `can convert brand order that's fully discounted through fixed amount discount and has payout fee`() {
        setBrandSettingToShowCommissionAsLineItem()

        val testProducts = brandShopifyIntegrationTestHelper.seedSkuMatchedProducts(
            brandsPosTester = brandsPosTester,
            numberOfProductPairs = 1,
            numberOfOptionPairsPerProduct = 1,
        )
        val faireProduct = testProducts.faireProducts.single()

        val brandOrder = brandFaireInternalClient.createOrderWithDefaults(
            brandOrder = InternalBrandOrder(
                items = listOf(
                    InternalOrderItem(
                        brandPriceCents = 10_00L,
                        quantity = 1,
                        productToken = faireProduct.token,
                        productOptionToken = faireProduct.options.single().token,
                        productName = faireProduct.name,
                        productOptionName = faireProduct.options.single().name,
                    ),
                ),
                discounts = listOf(
                    InternalBrandDiscount(
                        type = InternalBrandDiscount.DiscountType.FLAT_AMOUNT,
                        amount = moneyOf(10_00L, CurrencyUnit.USD),
                    ),
                ),
                payoutFee = InternalBrandOrder.InternalPayoutFee(
                    amount = moneyOf(30L, CurrencyUnit.USD),
                    amountBase = moneyOf(30L, CurrencyUnit.USD),
                ),
            ),
        )
        clock.advance(2, TimeUnit.HOURS)
        brandsPosTester.runFaireBrandPullTasks()
        shopifyIntegrationTester.runPullTasks()

        val shopifyOrder = convertToShopifyOrder(brandOrder.token!!)!!

        assertThat(shopifyOrder.lineItems).hasSize(2)
        assertThat(shopifyOrder.lineItems.first().price).isEqualTo(10.0)
        assertThat(shopifyOrder.lineItems.last()).assertPayoutFeeShopifyLineItem(
            expectedPrice = -0.30,
            expectedPropertyValue = "0.0% + $0.30",
        )
        with(shopifyOrder.discountCodes.single()) {
            // adjust discount from 10 to 9.7 so the total price after discount is non-negative
            assertThat(amount).isEqualTo("9.70")
            assertThat(type).isEqualTo(ShopifyOrder.DiscountCode.Type.fixed_amount)
        }
    }

    @Test
    fun `can convert brand order that's fully discounted through percentage amount discount and has commission and payout fee`() {
        setBrandSettingToShowCommissionAsLineItem()

        val testProducts = brandShopifyIntegrationTestHelper.seedSkuMatchedProducts(
            brandsPosTester = brandsPosTester,
            numberOfProductPairs = 1,
            numberOfOptionPairsPerProduct = 1,
        )
        val faireProduct = testProducts.faireProducts.single()

        val brandOrder = brandFaireInternalClient.createOrderWithDefaults(
            brandOrder = InternalBrandOrder(
                items = listOf(
                    InternalOrderItem(
                        brandPriceCents = 10_00L,
                        quantity = 1,
                        productToken = faireProduct.token,
                        productOptionToken = faireProduct.options.single().token,
                        productName = faireProduct.name,
                        productOptionName = faireProduct.options.single().name,
                    ),
                ),
                discounts = listOf(
                    InternalBrandDiscount(
                        type = InternalBrandDiscount.DiscountType.PERCENTAGE,
                        bps = 10_000L,
                        amount = moneyOf(0L, CurrencyUnit.USD),
                    ),
                ),
                commission = InternalBrandOrder.InternalCommission(
                    bps = 1500L,
                    amount = FaireMoney(
                        amountCents = 10_00L,
                        currency = CurrencyUnit.USD.name,
                    ),
                    amountBase = FaireMoney(
                        amountCents = 10_00,
                        currency = CurrencyUnit.USD.name,
                    ),
                    rateAmount = FaireMoney(
                        amountCents = 0L,
                        currency = CurrencyUnit.USD.name,
                    ),
                ),
                payoutFee = InternalBrandOrder.InternalPayoutFee(
                    amount = moneyOf(30L, CurrencyUnit.USD),
                    amountBase = moneyOf(30L, CurrencyUnit.USD),
                ),
            ),
        )

        clock.advance(2, TimeUnit.HOURS)
        brandsPosTester.runFaireBrandPullTasks()
        shopifyIntegrationTester.runPullTasks()

        val shopifyOrder = convertToShopifyOrder(brandOrder.token!!)!!

        with(shopifyOrder) {
            assertThat(lineItems).hasSize(3)
            assertThat(lineItems[0].price).isEqualTo(10.0)
            assertThat(lineItems[1]).assertCommissionShopifyLineItem(
                expectedPropertyValue = "15.0% + $9.70 new customer fee",
                expectedPrice = -9.7,
            )
            assertThat(lineItems[2]).assertPayoutFeeShopifyLineItem(
                expectedPrice = -0.30,
                expectedPropertyValue = "0.0% + $0.30",
            )
            assertThat(discountCodes.single().amount).isEqualTo("0.0")
            assertThat(discountCodes.single().type).isEqualTo(ShopifyOrder.DiscountCode.Type.fixed_amount)
        }
    }

    @Test
    fun `can convert brand order that's fully discounted through percentage discount and has payout fee`() {
        setBrandSettingToShowCommissionAsLineItem()

        val testProducts = brandShopifyIntegrationTestHelper.seedSkuMatchedProducts(
            brandsPosTester = brandsPosTester,
            numberOfProductPairs = 1,
            numberOfOptionPairsPerProduct = 1,
        )
        val faireProduct = testProducts.faireProducts.single()

        val brandOrder = brandFaireInternalClient.createOrderWithDefaults(
            brandOrder = InternalBrandOrder(
                items = listOf(
                    InternalOrderItem(
                        brandPriceCents = 10_00L,
                        quantity = 1,
                        productToken = faireProduct.token,
                        productOptionToken = faireProduct.options.single().token,
                        productName = faireProduct.name,
                        productOptionName = faireProduct.options.single().name,
                    ),
                ),
                discounts = listOf(
                    InternalBrandDiscount(
                        type = InternalBrandDiscount.DiscountType.PERCENTAGE,
                        amount = moneyOf(0, CurrencyUnit.USD),
                        bps = 110_00,
                    ),
                ),
                payoutFee = InternalBrandOrder.InternalPayoutFee(
                    amount = moneyOf(30L, CurrencyUnit.USD),
                    amountBase = moneyOf(30L, CurrencyUnit.USD),
                ),
            ),
        )
        clock.advance(2, TimeUnit.HOURS)
        brandsPosTester.runFaireBrandPullTasks()
        shopifyIntegrationTester.runPullTasks()

        val shopifyOrder = convertToShopifyOrder(brandOrder.token!!)!!

        assertThat(shopifyOrder.lineItems).hasSize(2)
        assertThat(shopifyOrder.lineItems.first().price).isEqualTo(10.0)
        assertThat(shopifyOrder.lineItems.last()).assertPayoutFeeShopifyLineItem(
            expectedPrice = -0.30,
            expectedPropertyValue = "0.0% + $0.30",
        )
        with(shopifyOrder.discountCodes.single()) {
            // adjust discount from 110% x 10 to 9.7 so the total price after discount is non-negative
            assertThat(amount).isEqualTo("9.7")
            assertThat(type).isEqualTo(ShopifyOrder.DiscountCode.Type.fixed_amount)
        }
    }

    @Test
    fun `converted brand order percentage discount should be calculated against item subtotal before fees`() {
        setBrandSettingToShowCommissionAsLineItem()

        val testProducts = brandShopifyIntegrationTestHelper.seedSkuMatchedProducts(
            brandsPosTester = brandsPosTester,
            numberOfProductPairs = 1,
            numberOfOptionPairsPerProduct = 1,
        )
        val faireProduct = testProducts.faireProducts.single()

        val brandOrder = brandFaireInternalClient.createOrderWithDefaults(
            brandOrder = InternalBrandOrder(
                items = listOf(
                    InternalOrderItem(
                        brandPriceCents = 100_00L,
                        quantity = 1,
                        productToken = faireProduct.token,
                        productOptionToken = faireProduct.options.single().token,
                        productName = faireProduct.name,
                        productOptionName = faireProduct.options.single().name,
                    ),
                ),
                discounts = listOf(
                    InternalBrandDiscount(
                        type = InternalBrandDiscount.DiscountType.PERCENTAGE,
                        amount = moneyOf(0, CurrencyUnit.USD),
                        bps = 11_00,
                    ),
                ),
                commission = InternalBrandOrder.InternalCommission(
                    amount = moneyOf(10_00L, CurrencyUnit.USD),
                    bps = 10_00,
                ),
                payoutFee = InternalBrandOrder.InternalPayoutFee(
                    amount = moneyOf(30L, CurrencyUnit.USD),
                    amountBase = moneyOf(30L, CurrencyUnit.USD),
                ),
            ),
        )
        clock.advance(2, TimeUnit.HOURS)
        brandsPosTester.runFaireBrandPullTasks()
        shopifyIntegrationTester.runPullTasks()

        val shopifyOrder = convertToShopifyOrder(brandOrder.token!!)!!

        assertThat(shopifyOrder.lineItems).hasSize(3)
        assertThat(shopifyOrder.lineItems.first().price).isEqualTo(100.0)
        assertThat(shopifyOrder.lineItems[1]).assertCommissionShopifyLineItem(
            expectedPrice = -10.0,
            expectedPropertyValue = "10.0%",
        )
        assertThat(shopifyOrder.lineItems[2]).assertPayoutFeeShopifyLineItem(
            expectedPrice = -0.30,
            expectedPropertyValue = "0.0% + $0.30",
        )
        with(shopifyOrder.discountCodes.single()) {
            // 100 x 11% = 11
            assertThat(amount).isEqualTo("11.0")
            assertThat(type).isEqualTo(ShopifyOrder.DiscountCode.Type.fixed_amount)
        }
    }

    @Test
    fun `do not sync over item taxes that are not applicable to brand`() {
        val faireProduct = brandShopifyIntegrationTestHelper.seedSkuMatchedProducts(
            brandsPosTester = brandsPosTester,
            numberOfProductPairs = 1,
            numberOfOptionPairsPerProduct = 1,
        ).faireProducts.single()

        // Not applicable to brand
        val notApplicableBrandTreatmentTaxItem = InternalTaxItem(
            name = "GST",
            retailerAmount = moneyOf(663, CurrencyUnit.AUD),
            brandAmount = moneyOf(349, CurrencyUnit.GBP),
            brandAdjustmentAmountMinor = 0,
            adjustmentAmountCents = 0,
            country = ISO3166Alpha3.AUS,
            informationalOnly = false,
            refundedAmountCents = 0,
            taxRate = 0.10,
            taxType = TaxItem.Type.AUSTRALIA_GST,
            taxableItemType = TaxItem.TaxableItemType.ORDER_ITEM,
            initialBrandOrderToken = "bo_token5678",
            brandTaxTreatment = TaxItem.BrandTaxTreatment.NOT_APPLICABLE,
        )

        // Not applicable to brand
        val informationOnlyTaxItem = InternalTaxItem(
            name = "GST",
            retailerAmount = moneyOf(21, CurrencyUnit.USD),
            brandAmount = moneyOf(21, CurrencyUnit.USD),
            brandAdjustmentAmountMinor = 0,
            adjustmentAmountCents = 0,
            country = ISO3166Alpha3.USA,
            state = "Washington",
            informationalOnly = true,
            refundedAmountCents = 0,
            taxRate = 0.05,
            taxType = TaxItem.Type.GST,
            taxableItemType = TaxItem.TaxableItemType.ORDER_ITEM,
            initialBrandOrderToken = "bo_token5678",
            brandTaxTreatment = TaxItem.BrandTaxTreatment.PAYOUT,
        )

        // Not applicable to brand
        val importVaxTaxTypeTaxItem = InternalTaxItem(
            name = "GST",
            retailerAmount = moneyOf(21, CurrencyUnit.USD),
            brandAmount = moneyOf(21, CurrencyUnit.USD),
            brandAdjustmentAmountMinor = 0,
            adjustmentAmountCents = 0,
            country = ISO3166Alpha3.USA,
            state = "Washington",
            informationalOnly = false,
            refundedAmountCents = 0,
            taxRate = 0.05,
            taxType = TaxItem.Type.IMPORT_VAT,
            taxableItemType = TaxItem.TaxableItemType.ORDER_ITEM,
            initialBrandOrderToken = "bo_token5678",
            brandTaxTreatment = TaxItem.BrandTaxTreatment.PAYOUT,
        )

        // Not applicable to brand
        val estimatedImportVaxTaxTypeTaxItem = InternalTaxItem(
            name = "GST",
            retailerAmount = moneyOf(21, CurrencyUnit.USD),
            brandAmount = moneyOf(21, CurrencyUnit.USD),
            brandAdjustmentAmountMinor = 0,
            adjustmentAmountCents = 0,
            country = ISO3166Alpha3.USA,
            state = "Washington",
            informationalOnly = false,
            refundedAmountCents = 0,
            taxRate = 0.05,
            taxType = TaxItem.Type.ESTIMATED_IMPORT_VAT,
            taxableItemType = TaxItem.TaxableItemType.ORDER_ITEM,
            initialBrandOrderToken = "bo_token5678",
            brandTaxTreatment = TaxItem.BrandTaxTreatment.PAYOUT,
        )

        // Applicable to brand
        val applicableTaxItem = InternalTaxItem(
            name = "HST",
            retailerAmount = moneyOf(55, CurrencyUnit.USD),
            brandAmount = moneyOf(55, CurrencyUnit.USD),
            brandAdjustmentAmountMinor = 0,
            adjustmentAmountCents = 0,
            country = ISO3166Alpha3.USA,
            state = "Washington",
            informationalOnly = false,
            refundedAmountCents = 0,
            taxRate = 0.13140000,
            taxType = TaxItem.Type.HST,
            taxableItemType = TaxItem.TaxableItemType.ORDER_ITEM,
            initialBrandOrderToken = "bo_token5678",
            brandTaxTreatment = TaxItem.BrandTaxTreatment.PAYOUT,
        )

        val brandOrder = brandFaireInternalClient.createOrderWithDefaults(
            InternalBrandOrder(
                items = listOf(
                    InternalOrderItem(
                        brandPriceCents = 10_00L,
                        quantity = 1,
                        productToken = faireProduct.token,
                        productOptionToken = faireProduct.options.single().token,
                        taxItems = listOf(
                            notApplicableBrandTreatmentTaxItem,
                            informationOnlyTaxItem,
                            importVaxTaxTypeTaxItem,
                            estimatedImportVaxTaxTypeTaxItem,
                            applicableTaxItem,
                        ),
                    ),
                ),
            ),
        )
        clock.advance(2, TimeUnit.HOURS)
        brandsPosTester.runFaireBrandPullTasks()
        shopifyIntegrationTester.runPullTasks()

        val shopifyOrder = convertToShopifyOrder(brandOrder.token!!)!!

        assertThat(shopifyOrder.totalTax).isEqualTo("0.55")
        with(shopifyOrder.lineItems.single()) {
            assertThat(taxLines.single()).isEqualTo(
                ShopifyLineItem.TaxLine(
                    title = "HST",
                    price = "0.55",
                    channelLiable = false,
                    rate = 0.1314,
                ),
            )
            assertThat(taxable).isTrue()
        }
    }

    @Test
    fun `populates zero tax line on line items when item has no taxes`() {
        val faireProduct = brandShopifyIntegrationTestHelper.seedSkuMatchedProducts(
            brandsPosTester = brandsPosTester,
            numberOfProductPairs = 1,
            numberOfOptionPairsPerProduct = 1,
        ).faireProducts.single()

        val brandOrder = brandFaireInternalClient.createOrderWithDefaults(
            InternalBrandOrder(
                items = listOf(
                    InternalOrderItem(
                        brandPriceCents = 10_00L,
                        quantity = 1,
                        productToken = faireProduct.token,
                        productOptionToken = faireProduct.options.single().token,
                        taxItems = listOf(),
                    ),
                ),
            ),
        )
        clock.advance(2, TimeUnit.HOURS)
        brandsPosTester.runFaireBrandPullTasks()
        shopifyIntegrationTester.runPullTasks()

        val shopifyOrder = convertToShopifyOrder(brandOrder.token!!)!!

        assertThat(shopifyOrder.totalTax).isEqualTo("0.00")
        with(shopifyOrder.lineItems.single { it.title == "Shopify Product 0" }) {
            assertThat(taxLines.single()).isEqualTo(
                ShopifyLineItem.TaxLine(
                    title = "Tax",
                    price = "0.00",
                    channelLiable = true,
                    rate = 0.0,
                ),
            )
            assertThat(taxable).isFalse()
        }
    }

    @Test
    fun `taxes pass through normally when order has taxes`() {
        val faireProduct = brandShopifyIntegrationTestHelper.seedSkuMatchedProducts(
            brandsPosTester = brandsPosTester,
            numberOfProductPairs = 1,
            numberOfOptionPairsPerProduct = 1,
        ).faireProducts.single()

        val applicableTaxItem = InternalTaxItem(
            name = "HST",
            retailerAmount = moneyOf(55, CurrencyUnit.USD),
            brandAmount = moneyOf(55, CurrencyUnit.USD),
            brandAdjustmentAmountMinor = 0,
            adjustmentAmountCents = 0,
            country = ISO3166Alpha3.USA,
            state = "Washington",
            informationalOnly = false,
            refundedAmountCents = 0,
            taxRate = 0.13140000,
            taxType = TaxItem.Type.HST,
            taxableItemType = TaxItem.TaxableItemType.ORDER_ITEM,
            initialBrandOrderToken = "bo_token5678",
            brandTaxTreatment = TaxItem.BrandTaxTreatment.PAYOUT,
        )

        val brandOrder = brandFaireInternalClient.createOrderWithDefaults(
            InternalBrandOrder(
                items = listOf(
                    InternalOrderItem(
                        brandPriceCents = 10_00L,
                        quantity = 1,
                        productToken = faireProduct.token,
                        productOptionToken = faireProduct.options.single().token,
                        taxItems = listOf(applicableTaxItem),
                    ),
                ),
            ),
        )
        clock.advance(2, TimeUnit.HOURS)
        brandsPosTester.runFaireBrandPullTasks()
        shopifyIntegrationTester.runPullTasks()

        val shopifyOrder = convertToShopifyOrder(brandOrder.token!!)!!

        assertThat(shopifyOrder.totalTax).isEqualTo("0.55")
        with(shopifyOrder.lineItems.single { it.title == "Shopify Product 0" }) {
            assertThat(taxLines.single()).isEqualTo(
                ShopifyLineItem.TaxLine(
                    title = "HST",
                    price = "0.55",
                    channelLiable = false,
                    rate = 0.1314,
                ),
            )
            assertThat(taxable).isTrue()
        }
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `convert insider partnership order with estimate range down to 0pct`() {
        val (originalBrandOrderToken, brandOrder) = createInsiderOrder(21)

        assertThat(convertToShopifyOrder(brandOrder.token!!)!!.noteAttributes).containsExactly(
            NoteAttribute("Store name", "Best company ever!"),
            NoteAttribute("Faire order number", "#${brandOrder.token!!.toToken<BRAND_ORDER>().forCustomer()}"),
            NoteAttribute("Original Faire order number", "#${originalBrandOrderToken.forCustomer()}"),
            NoteAttribute("Requested ship date", "ASAP"),
            // Estimated shipping 0.21 / 42.00 order value = 0.5%. +/- 1.5% and rounded = -1% - 2%
            NoteAttribute("Insider free shipping", "- $[0-2% of order value]\nFinal cost available on Faire"),
        )
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `convert insider partnership order with estimate range up to max brand wtp`() {
        val (originalBrandOrderToken, brandOrder) = createInsiderOrder(5_08)

        assertThat(convertToShopifyOrder(brandOrder.token!!)!!.noteAttributes).containsExactly(
            NoteAttribute("Store name", "Best company ever!"),
            NoteAttribute("Faire order number", "#${brandOrder.token!!.toToken<BRAND_ORDER>().forCustomer()}"),
            NoteAttribute("Original Faire order number", "#${originalBrandOrderToken.forCustomer()}"),
            NoteAttribute("Requested ship date", "ASAP"),
            // Estimated shipping 5.08 / 42.00 order value = 12.1%. +/- 1.5% and rounded = 10% - 13%
            NoteAttribute("Insider free shipping", "- $[11-13% of order value]\nFinal cost available on Faire"),
        )
    }

    @Test
    fun `use abbreviated state or province as province code when state is not available`() {
        val testProducts = brandShopifyIntegrationTestHelper.seedSkuMatchedProducts(
            brandsPosTester = brandsPosTester,
            numberOfProductPairs = 1,
            numberOfOptionPairsPerProduct = 1,
        )
        val faireProduct = testProducts.faireProducts.single()

        val addressWithNoState = Address(
            token = Token.generate<ADDRESS>().id,
            address1 = "123 Fake st.",
            city = "Warragul",
            postalCode = "1234",
            country = AUS.name,
            stateOrProvince = AUS_VIC,
        )

        val brandOrder = brandFaireInternalClient.createOrderWithDefaults(
            brandOrder = InternalBrandOrder(
                items = listOf(
                    InternalOrderItem(
                        brandPriceCents = 10_00L,
                        quantity = 1,
                        productToken = faireProduct.token,
                        productOptionToken = faireProduct.options.single().token,
                        productName = faireProduct.name,
                        productOptionName = faireProduct.options.single().name,
                    ),
                ),
                shippingAddress = addressWithNoState,
                billingAddress = addressWithNoState,
            ),
        )

        clock.advance(1, TimeUnit.HOURS)
        brandsPosTester.runFaireBrandPullTasks()
        shopifyIntegrationTester.runPullTasks()

        val convertedOrder = convertToShopifyOrder(brandOrder.token!!)

        with(convertedOrder!!) {
            assertThat(shippingAddress!!.provinceCode).isEqualTo("VIC")
            assertThat(billingAddress!!.provinceCode).isEqualTo("VIC")
        }
    }

    @Test
    fun `sort Shopify line items by product and option name`() {
        val testProducts = brandShopifyIntegrationTestHelper.seedSkuMatchedProducts(
            brandsPosTester = brandsPosTester,
            numberOfProductPairs = 2,
            numberOfOptionPairsPerProduct = 2,
        )
        val firstFaireProduct = testProducts.faireProducts[0]
        val secondFaireProduct = testProducts.faireProducts[1]

        val brandOrder = brandFaireInternalClient.createOrderWithDefaults(
            brandOrder = InternalBrandOrder(
                items = listOf(
                    InternalOrderItem(
                        brandPriceCents = 10_00L,
                        quantity = 1,
                        productToken = secondFaireProduct.token,
                        productOptionToken = secondFaireProduct.options[1].token,
                        productName = secondFaireProduct.name,
                        productOptionName = secondFaireProduct.options[1].name,
                    ),
                    InternalOrderItem(
                        brandPriceCents = 10_00L,
                        quantity = 1,
                        productToken = firstFaireProduct.token,
                        productOptionToken = firstFaireProduct.options[1].token,
                        productName = firstFaireProduct.name,
                        productOptionName = firstFaireProduct.options[1].name,
                    ),
                    InternalOrderItem(
                        brandPriceCents = 10_00L,
                        quantity = 1,
                        productToken = firstFaireProduct.token,
                        productOptionToken = firstFaireProduct.options[0].token,
                        productName = firstFaireProduct.name,
                        productOptionName = firstFaireProduct.options[0].name,
                    ),
                ),
            ),
        )

        clock.advance(1, TimeUnit.HOURS)
        brandsPosTester.runFaireBrandPullTasks()
        shopifyIntegrationTester.runPullTasks()

        val convertedOrder = convertToShopifyOrder(brandOrder.token!!)!!

        assertThat(convertedOrder.lineItems).extracting<String> { it.variantTitle }
            .containsExactly(
                firstFaireProduct.options[0].name,
                firstFaireProduct.options[1].name,
                secondFaireProduct.options[1].name,
            )
    }

    @Test
    fun `admin test order retailer with feature on adds Faire-TestOrder tag and note prefix`() {
        settingsMutator.writeSingleValue(ENABLE_ADMIN_BRAND_TEST_ORDERS_260914, true)
        settingsMutator.writeSingleValue(IS_ADMIN_TEST_ORDER_RETAILER, true)

        val shopifyOrder = createAndConvertSimpleBrandOrder()

        assertThat(shopifyOrder.test).isTrue()
        assertThat(shopifyOrder.tags!!.split(",")).contains(FAIRE_TEST_ORDER_TAG)
        assertThat(shopifyOrder.note).isEqualTo(FAIRE_TEST_ORDER_NOTE)
        assertThat(shopifyOrder.noteAttributes).contains(
            NoteAttribute(REQUESTED_SHIP_DATE, "DO NOT SHIP"),
        )
    }

    @Test
    fun `admin test order retailer with feature off does not add Faire-TestOrder tag or note prefix`() {
        settingsMutator.writeSingleValue(ENABLE_ADMIN_BRAND_TEST_ORDERS_260914, false)
        settingsMutator.writeSingleValue(IS_ADMIN_TEST_ORDER_RETAILER, true)

        val shopifyOrder = createAndConvertSimpleBrandOrder()

        assertThat(shopifyOrder.test).isFalse()
        assertThat(shopifyOrder.tags?.split(",") ?: listOf()).doesNotContain(FAIRE_TEST_ORDER_TAG)
        assertThat(shopifyOrder.note).doesNotStartWith(FAIRE_TEST_ORDER_NOTE)
        assertThat(shopifyOrder.noteAttributes).contains(
            NoteAttribute(REQUESTED_SHIP_DATE, "ASAP"),
        )
    }

    @Test
    fun `non-admin retailer with feature on does not add Faire-TestOrder tag or note prefix`() {
        settingsMutator.writeSingleValue(ENABLE_ADMIN_BRAND_TEST_ORDERS_260914, true)
        settingsMutator.writeSingleValue(IS_ADMIN_TEST_ORDER_RETAILER, false)

        val shopifyOrder = createAndConvertSimpleBrandOrder()

        assertThat(shopifyOrder.test).isFalse()
        assertThat(shopifyOrder.tags?.split(",") ?: listOf()).doesNotContain(FAIRE_TEST_ORDER_TAG)
        assertThat(shopifyOrder.note).doesNotStartWith(FAIRE_TEST_ORDER_NOTE)
        assertThat(shopifyOrder.noteAttributes).contains(
            NoteAttribute(REQUESTED_SHIP_DATE, "ASAP"),
        )
    }

    private fun createAndConvertSimpleBrandOrder(): ShopifyOrder {
        val faireProduct = createFaireProduct()
        val faireOption = faireProduct.options.single()
        shopifyClient.addProduct(
            product = ShopifyProduct(
                variants = listOf(
                    ShopifyProductVariant(
                        sku = faireOption.brandCode,
                    ),
                ),
            ),
        )
        val brandOrder = brandFaireInternalClient.createOrderWithDefaults(
            brandOrder = InternalBrandOrder(
                retailerToken = "r_defaulttoken",
                retailerName = "Hebert Candies",
                items = listOf(
                    InternalOrderItem(
                        productOptionToken = faireOption.token,
                        productToken = faireProduct.token,
                        brandPriceCents = 10_00L,
                    ),
                ),
                brandCurrency = CurrencyUnit.USD,
            ),
        )

        clock.advance(2, TimeUnit.HOURS)
        brandsPosTester.runFaireBrandPullTasks()
        shopifyIntegrationTester.runPullTasks()

        return convertToShopifyOrder(brandOrder.token!!)!!
    }

    private fun createInsiderOrder(estimatedShippingCents: Long): Pair<Token<BRAND_ORDER>, InternalBrandOrder> {
        val originalBrandOrderToken = Token.generate<BRAND_ORDER>()
        val faireProduct = createFaireProduct()
        val faireOption = faireProduct.options.single()
        shopifyClient.addProduct(
            ShopifyProduct(
                variants = listOf(
                    ShopifyProductVariant(
                        sku = faireOption.brandCode,
                    ),
                ),
            ),
        )
        val brandOrder = brandFaireInternalClient.createOrderWithDefaults(
            InternalBrandOrder(
                originalBrandOrderToken = originalBrandOrderToken.id,
                retailerName = "Best company ever!",
                items = listOf(
                    InternalOrderItem(
                        productOptionToken = faireOption.token,
                        productToken = faireProduct.token,
                        quantity = 10,
                    ),
                ),
                estimateShippingCost = moneyOf(estimatedShippingCents, CurrencyUnit.USD),
                freeShippingReason = INSIDER_MEMBERSHIP_BASIC_PARTNERSHIP_FD_T0_FREE_SHIPPING,
                insiderInformation = InternalBrandOrder.InsiderInformation(
                    brandInsiderPartnerWillingnessToPay = 13_00,
                    brandInsiderPartnerShippingCost = null,
                ),
            ),
        )

        brandsPosTester.runFaireBrandPullTasks()
        shopifyIntegrationTester.runPullTasks()
        return Pair(originalBrandOrderToken, brandOrder)
    }

    private fun buildPercentageBrandDiscount(bps: Long): InternalBrandDiscount {
        return InternalBrandDiscount(
            token = Token.generate<BRAND_DISCOUNT>().id,
            type = InternalBrandDiscount.DiscountType.PERCENTAGE,
            bps = bps,
        )
    }

    private fun buildCustomizations(n: Int): List<InternalOrderItem.Customization> {
        return List(n) { amount ->
            InternalOrderItem.Customization(
                Token.generate<ITEM_CUSTOMIZATION>().id,
                "TEXT",
                "😋 yum $amount 😋",
            )
        }
    }

    private fun convertToShopifyOrder(brandOrderToken: String): ShopifyOrder? {
        val convertedOrderMatch = transactor.callPrimary { session ->
            val dbBrandOrderMatch = FaireBrandOrderMatchQueries.singleOrNullByBrandOrderToken(
                session,
                brandsPosTester.posLinkId!!,
                brandOrderToken.toToken(),
            )
            brandOrderMatchConverter.convertBrandOrderMatch(
                session = session,
                dbOrderMatch = dbBrandOrderMatch!!,
                brandLinkId = brandsPosTester.getBrandLinkId(),
            )
        }
        return convertedOrderMatch?.shopifyOrder
    }

    private fun setBrandSettingToShowCommissionAsLineItem() {
        val newBrandSettings = brandsPosTester.getBrandSettings().copy(
            shopify_settings = BrandShopifySettings(
                order_commission = BrandShopifySettings.OrderCommissionType.AS_LINE_ITEM,
            ),
        )
        clock.advance(2, TimeUnit.HOURS)
        brandsPosTester.updateBrandSettings(RetailerPosUpdateBrandSettingsRequest(newBrandSettings))
    }

    @Test
    fun `converts order with total of zero and insider free shipping`() {
        val faireProduct = createFaireProduct()
        val faireOption = faireProduct.options.single()
        shopifyClient.addProduct(
            product = ShopifyProduct(
                variants = listOf(
                    ShopifyProductVariant(
                        sku = faireOption.brandCode,
                    ),
                ),
            ),
        )
        val requestedShipInstant = clock.currentInstant().plus(2, ChronoUnit.DAYS)
        val brandOrder = brandFaireInternalClient.createOrderWithDefaults(
            brandOrder = InternalBrandOrder(
                retailerName = "Hebert Candies",
                requestedShipDate = requestedShipInstant.toEpochMilli(),
                items = listOf(
                    InternalOrderItem(
                        productOptionToken = faireOption.token,
                        productToken = faireProduct.token,
                        brandPriceCents = 0L,
                    ),
                ),
                brandCurrency = CurrencyUnit.EUR,
                commission = InternalBrandOrder.InternalCommission(
                    amount = moneyOf(0L, CurrencyUnit.EUR),
                    bps = 15_00,
                ),
                payoutFee = InternalBrandOrder.InternalPayoutFee(
                    amount = moneyOf(amount = 0, currency = CurrencyUnit.EUR),
                    bps = 0,
                    amountBase = moneyOf(amount = 0, currency = CurrencyUnit.EUR),
                ),
                insiderInformation = InternalBrandOrder.InsiderInformation(
                    brandInsiderPartnerShippingCost = moneyOf(amount = 0, currency = CurrencyUnit.EUR),
                    brandInsiderPartnerWillingnessToPay = 1300,
                ),
                estimateShippingCost = moneyOf(amount = 100, currency = CurrencyUnit.EUR),
                freeShippingReason = FreeShippingReason.INSIDER_MEMBERSHIP_BASIC_PARTNERSHIP_FD_T0_FREE_SHIPPING_LEGACY,
            ),
        )

        clock.advance(2, TimeUnit.HOURS)
        brandsPosTester.runFaireBrandPullTasks()
        shopifyIntegrationTester.runPullTasks()

        val shopifyOrder = convertToShopifyOrder(brandOrder.token!!)!!

        val insiderNote = shopifyOrder.noteAttributes.single { it.name == ConversionConstants.INSIDER_FREE_SHIPPING }
        assertThat(insiderNote.value_).isEqualTo("- Final cost available on Faire")
    }

    @Test
    fun `removes URLs from address fields`() {
        val testProducts = brandShopifyIntegrationTestHelper.seedSkuMatchedProducts(
            brandsPosTester = brandsPosTester,
            numberOfProductPairs = 1,
            numberOfOptionPairsPerProduct = 1,
        )
        val faireProduct = testProducts.faireProducts.single()

        val addressWithUrls = Address(
            token = Token.generate<ADDRESS>().id,
            name = "John Smith",
            address1 = "123 Main St https://example.com",
            address2 = "Apt 4B www.test.com more info",
            city = "Seattle",
            state = "Washington",
            postalCode = "98101",
            country = Country.USA.name,
        )

        val brandOrder = brandFaireInternalClient.createOrderWithDefaults(
            brandOrder = InternalBrandOrder(
                retailerName = "Test Company",
                shippingAddress = addressWithUrls,
                billingAddress = addressWithUrls,
                items = listOf(
                    InternalOrderItem(
                        productToken = faireProduct.token,
                        productOptionToken = faireProduct.options.single().token,
                        quantity = 1,
                        brandPriceCents = 100_00,
                    ),
                ),
            ),
        )

        clock.advance(2, TimeUnit.HOURS)
        brandsPosTester.runFaireBrandPullTasks()
        shopifyIntegrationTester.runPullTasks()

        // By default in tests, URL removal is enabled
        val shopifyOrder = convertToShopifyOrder(brandOrder.token!!)!!

        with(shopifyOrder.shippingAddress!!) {
            assertThat(address1).isEqualTo("123 Main St")
            assertThat(address2).isEqualTo("Apt 4B  more info")
        }
        with(shopifyOrder.billingAddress!!) {
            assertThat(address1).isEqualTo("123 Main St")
            assertThat(address2).isEqualTo("Apt 4B  more info")
        }
    }

    @Test
    fun `case pack normalization - UNIT mode orders unchanged`() {
        val faireProduct = productBuilderProvider.get()
            .setName("Test Product")
            .setLifecycleState(PUBLISHED)
            .setUnitMultiplier(12L)
            .addProductOption(productVariants = listOf()) { lifecycleState = PUBLISHED }
            .build(brandsPosTester.brandToken)
        brandsPosTester.runFaireBrandPullTasks()

        val shopifyProduct = shopifyClient.addProduct(
            ShopifyProduct(
                title = "Test Product",
                variants = listOf(
                    ShopifyProductVariant(
                        option1 = "Default",
                        sku = faireProduct.options.single().brandCode,
                    ),
                ),
            ),
        )
        shopifyIntegrationTester.runPullTasks()

        brandsPosTester.matchSingle(
            faireProduct.options.single().token!!.toToken(),
            shopifyProduct.variants.single().id!!.toString(),

            releaseConflictingMatches = true,
        )

        brandsPosTester.updateBrandSettings(
            RetailerPosUpdateBrandSettingsRequest(
                settings = brandsPosTester.getBrandSettings().copy(sellingMethod = SellingMethod.UNIT),
            ),
        )
        clock.advance(1, TimeUnit.HOURS)

        val brandOrder = brandFaireInternalClient.createOrderWithDefaults(
            InternalBrandOrder(
                items = listOf(
                    InternalOrderItem(
                        productToken = faireProduct.token,
                        productOptionToken = faireProduct.options.single().token,
                        quantity = 24,
                        brandPriceCents = 5_00,
                    ),
                ),
            ),
        )

        brandsPosTester.runFaireBrandPullTasks()
        shopifyIntegrationTester.runPullTasks()

        val shopifyOrder = convertToShopifyOrder(brandOrder.token!!)!!

        with(shopifyOrder.lineItems.first()) {
            assertThat(quantity).isEqualTo(24)
            assertThat(price).isEqualTo(5.0)
        }
    }

    @Test
    fun `case pack normalization - CASE mode quantities divided and prices multiplied`() {
        val faireProduct = productBuilderProvider.get()
            .setName("Test Product")
            .setLifecycleState(PUBLISHED)
            .setUnitMultiplier(12L)
            .addProductOption(productVariants = listOf()) { lifecycleState = PUBLISHED }
            .build(brandsPosTester.brandToken)
        brandsPosTester.runFaireBrandPullTasks()

        val shopifyProduct = shopifyClient.addProduct(
            ShopifyProduct(
                title = "Test Product",
                variants = listOf(
                    ShopifyProductVariant(
                        option1 = "Default",
                        sku = faireProduct.options.single().brandCode,
                    ),
                ),
            ),
        )
        shopifyIntegrationTester.runPullTasks()

        brandsPosTester.matchSingle(
            faireProduct.options.single().token!!.toToken(),
            shopifyProduct.variants.single().id!!.toString(),

            releaseConflictingMatches = true,
        )

        brandsPosTester.updateBrandSettings(
            RetailerPosUpdateBrandSettingsRequest(
                settings = brandsPosTester.getBrandSettings().copy(sellingMethod = SellingMethod.CASE),
            ),
        )
        clock.advance(1, TimeUnit.HOURS)

        val brandOrder = brandFaireInternalClient.createOrderWithDefaults(
            InternalBrandOrder(
                items = listOf(
                    InternalOrderItem(
                        productToken = faireProduct.token,
                        productOptionToken = faireProduct.options.single().token,
                        quantity = 24,
                        brandPriceCents = 5_00,
                    ),
                ),
            ),
        )

        brandsPosTester.runFaireBrandPullTasks()
        shopifyIntegrationTester.runPullTasks()

        val shopifyOrder = convertToShopifyOrder(brandOrder.token!!)!!

        with(shopifyOrder.lineItems.first()) {
            assertThat(quantity).isEqualTo(2) // 24 / 12 = 2 cases
            assertThat(price).isEqualTo(60.0) // $5 * 12 = $60 per case
        }
    }

    @Test
    fun `case pack normalization - MIXED mode quantities divided and prices multiplied`() {
        val faireProduct = productBuilderProvider.get()
            .setName("Test Product")
            .setLifecycleState(PUBLISHED)
            .setUnitMultiplier(12L)
            .addProductOption(productVariants = listOf()) { lifecycleState = PUBLISHED }
            .build(brandsPosTester.brandToken)
        brandsPosTester.runFaireBrandPullTasks()

        val shopifyProduct = shopifyClient.addProduct(
            ShopifyProduct(
                title = "Test Product",
                variants = listOf(
                    ShopifyProductVariant(
                        option1 = "Default",
                        sku = faireProduct.options.single().brandCode,
                    ),
                ),
            ),
        )
        shopifyIntegrationTester.runPullTasks()

        brandsPosTester.matchSingle(
            faireProduct.options.single().token!!.toToken(),
            shopifyProduct.variants.single().id!!.toString(),

            releaseConflictingMatches = true,
        )

        brandsPosTester.updateBrandSettings(
            RetailerPosUpdateBrandSettingsRequest(
                settings = brandsPosTester.getBrandSettings().copy(sellingMethod = SellingMethod.MIXED),
            ),
        )
        clock.advance(1, TimeUnit.HOURS)

        val brandOrder = brandFaireInternalClient.createOrderWithDefaults(
            InternalBrandOrder(
                items = listOf(
                    InternalOrderItem(
                        productToken = faireProduct.token,
                        productOptionToken = faireProduct.options.single().token,
                        quantity = 24,
                        brandPriceCents = 5_00,
                    ),
                ),
            ),
        )

        brandsPosTester.runFaireBrandPullTasks()
        shopifyIntegrationTester.runPullTasks()

        val shopifyOrder = convertToShopifyOrder(brandOrder.token!!)!!

        with(shopifyOrder.lineItems.first()) {
            assertThat(quantity).isEqualTo(2) // 24 / 12 = 2 cases
            assertThat(price).isEqualTo(60.0) // $5 * 12 = $60 per case
        }
    }

    @Test
    fun `case pack normalization - orders before preference timestamp are not normalized`() {
        val faireProduct = productBuilderProvider.get()
            .setName("Test Product")
            .setLifecycleState(PUBLISHED)
            .setUnitMultiplier(12L)
            .addProductOption(productVariants = listOf()) { lifecycleState = PUBLISHED }
            .build(brandsPosTester.brandToken)
        brandsPosTester.runFaireBrandPullTasks()

        val shopifyProduct = shopifyClient.addProduct(
            ShopifyProduct(
                title = "Test Product",
                variants = listOf(
                    ShopifyProductVariant(
                        option1 = "Default",
                        sku = faireProduct.options.single().brandCode,
                    ),
                ),
            ),
        )
        shopifyIntegrationTester.runPullTasks()

        brandsPosTester.matchSingle(
            faireProduct.options.single().token!!.toToken(),
            shopifyProduct.variants.single().id!!.toString(),

            releaseConflictingMatches = true,
        )

        val brandOrder = brandFaireInternalClient.createOrderWithDefaults(
            InternalBrandOrder(
                items = listOf(
                    InternalOrderItem(
                        productToken = faireProduct.token,
                        productOptionToken = faireProduct.options.single().token,
                        quantity = 24,
                        brandPriceCents = 5_00,
                    ),
                ),
            ),
        )

        clock.advance(1, TimeUnit.HOURS)

        brandsPosTester.updateBrandSettings(
            RetailerPosUpdateBrandSettingsRequest(
                settings = brandsPosTester.getBrandSettings().copy(sellingMethod = SellingMethod.CASE),
            ),
        )

        brandsPosTester.runFaireBrandPullTasks()
        shopifyIntegrationTester.runPullTasks()

        val shopifyOrder = convertToShopifyOrder(brandOrder.token!!)!!

        with(shopifyOrder.lineItems.first()) {
            assertThat(quantity).isEqualTo(24)
            assertThat(price).isEqualTo(5.0)
        }
    }

    private fun createFaireProduct(): Product {
        return productBuilderProvider.get()
            .setLifecycleState(UNPUBLISHED)
            .setUnitMultiplier(1L)
            .addProductOption(
                productVariants = listOf(),
                brandCode = "ABC-123 ${SecureRandomString.random(6)}",
            ) { lifecycleState = UNPUBLISHED }
            .build(brandsPosTester.brandToken)
    }
}

private fun ObjectAssert<ShopifyLineItem>.assertCommissionShopifyLineItem(
    expectedPropertyValue: String,
    expectedPrice: Double,
): ObjectAssert<ShopifyLineItem> {
    satisfies { shopifyLineItem ->
        assertThat(shopifyLineItem).isEqualTo(
            ShopifyLineItem(
                title = ConversionConstants.COMMISSION,
                quantity = 1,
                requiresShipping = false,
                fulfillmentStatus = ShopifyLineItem.FulfillmentStatus.not_eligible,
                properties = listOf(
                    ShopifyLineItem.Property(
                        ConversionConstants.COMMISSION_PAYOUT_FEE_LINE_ITEM_PROPERTY_NAME,
                        expectedPropertyValue,
                    ),
                ),
                price = expectedPrice,
                sku = ConversionConstants.COMMISSION_LINE_ITEM_SKU,
                taxable = false,
            ),
        )
    }
    return this
}

private fun ObjectAssert<ShopifyLineItem>.assertPayoutFeeShopifyLineItem(
    expectedPropertyValue: String,
    expectedPrice: Double,
): ObjectAssert<ShopifyLineItem> {
    satisfies { shopifyLineItem ->
        assertThat(shopifyLineItem).isEqualTo(
            ShopifyLineItem(
                title = ConversionConstants.PAYOUT_FEE,
                quantity = 1,
                requiresShipping = false,
                fulfillmentStatus = ShopifyLineItem.FulfillmentStatus.not_eligible,
                properties = listOf(
                    ShopifyLineItem.Property(
                        ConversionConstants.COMMISSION_PAYOUT_FEE_LINE_ITEM_PROPERTY_NAME,
                        expectedPropertyValue,
                    ),
                ),
                price = expectedPrice,
                sku = ConversionConstants.PAYOUT_FEE_LINE_ITEM_SKU,
                taxable = false,
            ),
        )
    }
    return this
}
