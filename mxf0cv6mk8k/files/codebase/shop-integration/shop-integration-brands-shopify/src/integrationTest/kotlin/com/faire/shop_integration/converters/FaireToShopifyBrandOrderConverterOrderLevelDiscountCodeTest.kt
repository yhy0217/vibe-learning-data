package com.faire.shop_integration.converters

import com.faire.common.Token
import com.faire.common.TokenType.BRAND_DISCOUNT
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.time.TestClock
import com.faire.money.MoneyUtils
import com.faire.persistence.Transactor
import com.faire.proto.currency.CurrencyUnit
import com.faire.proto.shopify.ShopifyOrder
import com.faire.retailers.internal_service.InternalBrandDiscount
import com.faire.retailers.internal_service.InternalBrandOrder
import com.faire.retailers.internal_service.InternalOrderItem
import com.faire.settings.SettingsMutator
import com.faire.settings.ShopIntegrationSetting.SHOPIFY_ORDER_LEVEL_DISCOUNT_CODE_ENABLED
import com.faire.shop_integration.BrandShopifySettings
import com.faire.shop_integration.RetailerPosUpdateBrandSettingsRequest
import com.faire.shop_integration.faire.brand.BrandShopifyIntegrationTestHelper
import com.faire.shop_integration.faire.brand.order_match.FaireBrandOrderMatchQueries
import com.faire.shop_integration.link.brand.sync.shopify.brandorder.BrandOrderMatchConverter
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.clients.faire.FakeBrandFaireInternalClient
import com.faire.test.shop_integration.integration.ShopifyIntegrationTester
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_ORDER_SYNC)
internal class FaireToShopifyBrandOrderConverterOrderLevelDiscountCodeTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var brandFaireInternalClient: FakeBrandFaireInternalClient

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
    private lateinit var settingsMutator: SettingsMutator

    private lateinit var brandsPosTester: BrandsPosTester

    @BeforeEach
    fun setup() {
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()

        clock.advance(2, TimeUnit.HOURS)
    }

    @Test
    fun `order-level discount code folds item promos into discount_codes and note attributes`() {
        val testProducts = brandShopifyIntegrationTestHelper.seedSkuMatchedProducts(
            brandsPosTester = brandsPosTester,
            numberOfProductPairs = 2,
            numberOfOptionPairsPerProduct = 2,
        )

        val faireProduct1 = testProducts.faireProducts[0]
        val faireProduct2 = testProducts.faireProducts[1]
        val shopifyProduct1Variants = testProducts.shopifyProducts[0].variants
        val shopifyProduct2Variants = testProducts.shopifyProducts[1].variants

        val item1Price = 4450L
        val item1Quantity = 4L
        val item1DiscountBps = 3300L

        val item2Price = 8500L
        val item2Quantity = 2L

        val item3Price = 1009L
        val item3Quantity = 3L
        val item3DiscountBps = 9000L

        val item4Price = 130L
        val item4Quantity = 1L
        val item4DiscountBps = 500L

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
                    InternalOrderItem(
                        brandPriceCents = item4Price,
                        quantity = item4Quantity,
                        productToken = faireProduct1.token,
                        productOptionToken = faireProduct1.options[1].token,
                        discounts = listOf(buildPercentageBrandDiscount(item4DiscountBps)),
                    ),
                ),
                processingAt = clock.currentTimeMillis(),
            ),
        )

        clock.advance(2, TimeUnit.HOURS)
        brandsPosTester.runFaireBrandPullTasks()
        shopifyIntegrationTester.runPullTasks()

        settingsMutator.writeSingleValue(SHOPIFY_ORDER_LEVEL_DISCOUNT_CODE_ENABLED, true)
        val newOrder = convertToShopifyOrder(brandOrder.token!!)!!

        assertThat(newOrder.lineItems).hasSize(4)
        assertThat(newOrder.lineItems).allMatch { it.price!! > 0.0 }
        assertThat(newOrder.discountCodes.single()).isEqualTo(
            ShopifyOrder.DiscountCode(
                code = ConversionConstants.ITEM_LEVEL_DISCOUNT_CODE,
                amount = "86.04",
                type = ShopifyOrder.DiscountCode.Type.fixed_amount,
            ),
        )
        assertThat(newOrder.noteAttributes.filter { it.name.orEmpty().startsWith("Faire promo") }).containsExactly(
            ShopifyOrder.NoteAttribute(
                name = "Faire promo · Shopify Product 0 (${shopifyProduct1Variants[0].title})",
                value_ = "-33% (-$58.74)",
            ),
            ShopifyOrder.NoteAttribute(
                name = "Faire promo · Shopify Product 0 (${shopifyProduct1Variants[1].title})",
                value_ = "-5% (-$0.06)",
            ),
            ShopifyOrder.NoteAttribute(
                name = "Faire promo · Shopify Product 1 (${shopifyProduct2Variants[1].title})",
                value_ = "-90% (-$27.24)",
            ),
        )
        val grossLineItemsCents = item1Price * item1Quantity + item2Price * item2Quantity +
            item3Price * item3Quantity + item4Price * item4Quantity
        assertThat(newOrder.totalLineItemsPrice).isEqualTo(MoneyUtils.convertCentsToDollars(grossLineItemsCents).toString())
        assertThat(newOrder.noteAttributes.filter { it.name == "Faire order number" }).hasSize(1)

        // Everything else on the order (customer, addresses, tags, etc.) is untouched by the
        // toggle; the fields already asserted directly above are the only ones expected to differ.
        settingsMutator.writeSingleValue(SHOPIFY_ORDER_LEVEL_DISCOUNT_CODE_ENABLED, false)
        val legacyOrder = convertToShopifyOrder(brandOrder.token!!)!!
        assertThat(
            newOrder.copy(
                lineItems = legacyOrder.lineItems,
                discountCodes = legacyOrder.discountCodes,
                noteAttributes = legacyOrder.noteAttributes,
                totalLineItemsPrice = legacyOrder.totalLineItemsPrice,
            ),
        ).isEqualTo(legacyOrder)
    }

    @Test
    fun `order-level discount code disabled leaves the legacy line-item discount path unchanged`() {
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

        val item4Price = 130L
        val item4Quantity = 1L
        val item4DiscountBps = 500L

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
                    InternalOrderItem(
                        brandPriceCents = item4Price,
                        quantity = item4Quantity,
                        productToken = faireProduct1.token,
                        productOptionToken = faireProduct1.options[1].token,
                        discounts = listOf(buildPercentageBrandDiscount(item4DiscountBps)),
                    ),
                ),
                processingAt = clock.currentTimeMillis(),
            ),
        )

        clock.advance(2, TimeUnit.HOURS)
        brandsPosTester.runFaireBrandPullTasks()
        shopifyIntegrationTester.runPullTasks()

        settingsMutator.writeSingleValue(SHOPIFY_ORDER_LEVEL_DISCOUNT_CODE_ENABLED, false)
        val legacyOrder = convertToShopifyOrder(brandOrder.token!!)!!

        val (orderLineItems, discountLineItems) = legacyOrder.lineItems.partition { it.price!! > 0.0 }
        assertThat(orderLineItems.map { it.price }).containsExactlyInAnyOrder(44.50, 85.00, 10.09, 1.30)
        assertThat(discountLineItems.map { it.title }).containsExactlyInAnyOrder(
            "Shopify Product 0 -33%",
            "Shopify Product 0 -5%",
            "Shopify Product 1 -90%",
        )
        assertThat(discountLineItems.map { it.price }).containsExactlyInAnyOrder(-58.74, -0.06, -27.24)
        assertThat(discountLineItems).allMatch { it.sku == ConversionConstants.DISCOUNT_LINE_ITEM_SKU }

        assertThat(legacyOrder.discountCodes.single()).isEqualTo(
            ShopifyOrder.DiscountCode(
                code = null,
                amount = null,
                type = ShopifyOrder.DiscountCode.Type.fixed_amount,
            ),
        )
        assertThat(legacyOrder.noteAttributes).noneMatch { it.name.orEmpty().startsWith("Faire promo") }

        val grossLineItemsCents = item1Price * item1Quantity + item2Price * item2Quantity +
            item3Price * item3Quantity + item4Price * item4Quantity
        val itemLevelDiscountCents = 5874L + 2724L + 6L
        assertThat(legacyOrder.totalLineItemsPrice).isEqualTo(
            MoneyUtils.convertCentsToDollars(grossLineItemsCents - itemLevelDiscountCents).toString(),
        )
    }

    @Test
    fun `order-level discount code caps combined amount using the legacy percent-promo base`() {
        val testProducts = brandShopifyIntegrationTestHelper.seedSkuMatchedProducts(
            brandsPosTester = brandsPosTester,
            numberOfProductPairs = 2,
            numberOfOptionPairsPerProduct = 1,
        )
        val faireProduct1 = testProducts.faireProducts[0]
        val faireProduct2 = testProducts.faireProducts[1]

        val brandOrder = brandFaireInternalClient.createOrderWithDefaults(
            InternalBrandOrder(
                items = listOf(
                    InternalOrderItem(
                        brandPriceCents = 100_00L,
                        quantity = 2,
                        productToken = faireProduct1.token,
                        productOptionToken = faireProduct1.options.single().token,
                        discounts = listOf(buildPercentageBrandDiscount(10_00L)),
                    ),
                    InternalOrderItem(
                        brandPriceCents = 50_00L,
                        quantity = 1,
                        productToken = faireProduct2.token,
                        productOptionToken = faireProduct2.options.single().token,
                    ),
                ),
                discounts = listOf(
                    InternalBrandDiscount(
                        token = Token.generate<BRAND_DISCOUNT>().id,
                        code = "SPRING10",
                        type = InternalBrandDiscount.DiscountType.PERCENTAGE,
                        amount = moneyOf(0, CurrencyUnit.USD),
                        bps = 10_00,
                        includesFreeShipping = false,
                    ),
                ),
                processingAt = clock.currentTimeMillis(),
            ),
        )

        clock.advance(2, TimeUnit.HOURS)
        brandsPosTester.runFaireBrandPullTasks()
        shopifyIntegrationTester.runPullTasks()

        settingsMutator.writeSingleValue(SHOPIFY_ORDER_LEVEL_DISCOUNT_CODE_ENABLED, false)
        val legacyOrder = convertToShopifyOrder(brandOrder.token!!)!!
        assertThat(legacyOrder.discountCodes.single()).isEqualTo(
            ShopifyOrder.DiscountCode(
                code = "SPRING10",
                amount = "23.0",
                type = ShopifyOrder.DiscountCode.Type.fixed_amount,
            ),
        )
        assertThat(legacyOrder.lineItems).anySatisfy { lineItem ->
            assertThat(lineItem.title).isEqualTo("Shopify Product 0 -10%")
            assertThat(lineItem.price).isEqualTo(-20.0)
            assertThat(lineItem.sku).isEqualTo(ConversionConstants.DISCOUNT_LINE_ITEM_SKU)
        }

        settingsMutator.writeSingleValue(SHOPIFY_ORDER_LEVEL_DISCOUNT_CODE_ENABLED, true)
        val newOrder = convertToShopifyOrder(brandOrder.token!!)!!
        assertThat(newOrder.discountCodes.single()).isEqualTo(
            ShopifyOrder.DiscountCode(
                code = "SPRING10 + ${ConversionConstants.ITEM_LEVEL_DISCOUNT_CODE}",
                amount = "43.00",
                type = ShopifyOrder.DiscountCode.Type.fixed_amount,
            ),
        )
        assertThat(newOrder.discountCodes.single().amount).isNotEqualTo("45.00")
        assertThat(newOrder.lineItems).hasSize(2)
        val promoNotes = newOrder.noteAttributes.filter { it.name.orEmpty().startsWith("Faire promo") }
        assertThat(promoNotes).hasSize(1)
        assertThat(promoNotes.single().value_).isEqualTo("-10% (-$20.00)")
        assertThat(newOrder.totalLineItemsPrice).isEqualTo(MoneyUtils.convertCentsToDollars(25_000L).toString())
    }

    @Test
    fun `order-level discount code keeps commission and payout fee lines identical to legacy`() {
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
                        discounts = listOf(buildPercentageBrandDiscount(90_00L)),
                    ),
                ),
                commission = InternalBrandOrder.InternalCommission(
                    amount = moneyOf(10_00L, CurrencyUnit.USD),
                    bps = 15_00,
                    amountBase = moneyOf(10_00L, CurrencyUnit.USD),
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

        settingsMutator.writeSingleValue(SHOPIFY_ORDER_LEVEL_DISCOUNT_CODE_ENABLED, false)
        val legacyOrder = convertToShopifyOrder(brandOrder.token!!)!!
        settingsMutator.writeSingleValue(SHOPIFY_ORDER_LEVEL_DISCOUNT_CODE_ENABLED, true)
        val newOrder = convertToShopifyOrder(brandOrder.token!!)!!

        val feeSkus = setOf(
            ConversionConstants.COMMISSION_LINE_ITEM_SKU,
            ConversionConstants.PAYOUT_FEE_LINE_ITEM_SKU,
        )
        assertThat(newOrder.lineItems.filter { it.sku in feeSkus })
            .isEqualTo(legacyOrder.lineItems.filter { it.sku in feeSkus })
        assertThat(newOrder.discountCodes.single()).isEqualTo(
            ShopifyOrder.DiscountCode(
                code = ConversionConstants.ITEM_LEVEL_DISCOUNT_CODE,
                amount = "9.00",
                type = ShopifyOrder.DiscountCode.Type.fixed_amount,
            ),
        )
        assertThat(newOrder.totalLineItemsPrice).isEqualTo(
            MoneyUtils.convertCentsToDollars(
                MoneyUtils.convertDollarsToCents(legacyOrder.totalLineItemsPrice!!.toDouble()) + 900L,
            ).toString(),
        )
    }

    @Test
    fun `order-level discount code is a no-op when the order has no discounts`() {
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
            ),
        )
        clock.advance(2, TimeUnit.HOURS)
        brandsPosTester.runFaireBrandPullTasks()
        shopifyIntegrationTester.runPullTasks()

        settingsMutator.writeSingleValue(SHOPIFY_ORDER_LEVEL_DISCOUNT_CODE_ENABLED, true)
        val newOrder = convertToShopifyOrder(brandOrder.token!!)!!
        settingsMutator.writeSingleValue(SHOPIFY_ORDER_LEVEL_DISCOUNT_CODE_ENABLED, false)
        val legacyOrder = convertToShopifyOrder(brandOrder.token!!)!!
        assertThat(newOrder).isEqualTo(legacyOrder)
    }

    @Test
    fun `code-less order-level discount is labeled with the default discount code`() {
        val faireProduct = brandShopifyIntegrationTestHelper.seedSkuMatchedProducts(
            brandsPosTester = brandsPosTester,
            numberOfProductPairs = 1,
            numberOfOptionPairsPerProduct = 1,
        ).faireProducts.single()

        val brandOrder = brandFaireInternalClient.createOrderWithDefaults(
            InternalBrandOrder(
                items = listOf(
                    InternalOrderItem(
                        brandPriceCents = 100_00L,
                        quantity = 1,
                        productToken = faireProduct.token,
                        productOptionToken = faireProduct.options.single().token,
                        discounts = listOf(buildPercentageBrandDiscount(10_00L)),
                    ),
                ),
                discounts = listOf(
                    InternalBrandDiscount(
                        token = Token.generate<BRAND_DISCOUNT>().id,
                        code = null,
                        type = InternalBrandDiscount.DiscountType.PERCENTAGE,
                        amount = moneyOf(0, CurrencyUnit.USD),
                        bps = 10_00,
                        includesFreeShipping = false,
                    ),
                ),
                processingAt = clock.currentTimeMillis(),
            ),
        )

        clock.advance(2, TimeUnit.HOURS)
        brandsPosTester.runFaireBrandPullTasks()
        shopifyIntegrationTester.runPullTasks()

        settingsMutator.writeSingleValue(SHOPIFY_ORDER_LEVEL_DISCOUNT_CODE_ENABLED, true)
        val newOrder = convertToShopifyOrder(brandOrder.token!!)!!
        assertThat(newOrder.discountCodes.single()).isEqualTo(
            ShopifyOrder.DiscountCode(
                code = "${ConversionConstants.DEFAULT_DISCOUNT_CODE} + ${ConversionConstants.ITEM_LEVEL_DISCOUNT_CODE}",
                amount = "19.00",
                type = ShopifyOrder.DiscountCode.Type.fixed_amount,
            ),
        )
    }

    @Test
    fun `zero-amount order-level discount does not prefix the item-level label`() {
        val faireProduct = brandShopifyIntegrationTestHelper.seedSkuMatchedProducts(
            brandsPosTester = brandsPosTester,
            numberOfProductPairs = 1,
            numberOfOptionPairsPerProduct = 1,
        ).faireProducts.single()

        val brandOrder = brandFaireInternalClient.createOrderWithDefaults(
            InternalBrandOrder(
                items = listOf(
                    InternalOrderItem(
                        brandPriceCents = 100_00L,
                        quantity = 1,
                        productToken = faireProduct.token,
                        productOptionToken = faireProduct.options.single().token,
                        discounts = listOf(buildPercentageBrandDiscount(10_00L)),
                    ),
                ),
                discounts = listOf(
                    InternalBrandDiscount(
                        token = Token.generate<BRAND_DISCOUNT>().id,
                        code = null,
                        type = InternalBrandDiscount.DiscountType.FLAT_AMOUNT,
                        amount = moneyOf(0, CurrencyUnit.USD),
                        includesFreeShipping = true,
                    ),
                ),
                processingAt = clock.currentTimeMillis(),
            ),
        )

        clock.advance(2, TimeUnit.HOURS)
        brandsPosTester.runFaireBrandPullTasks()
        shopifyIntegrationTester.runPullTasks()

        settingsMutator.writeSingleValue(SHOPIFY_ORDER_LEVEL_DISCOUNT_CODE_ENABLED, true)
        val newOrder = convertToShopifyOrder(brandOrder.token!!)!!
        assertThat(newOrder.discountCodes.single()).isEqualTo(
            ShopifyOrder.DiscountCode(
                code = ConversionConstants.ITEM_LEVEL_DISCOUNT_CODE,
                amount = "10.00",
                type = ShopifyOrder.DiscountCode.Type.fixed_amount,
            ),
        )
    }

    @Test
    fun `zero-amount free-shipping order-level discount code does not prefix the item-level label`() {
        val faireProduct = brandShopifyIntegrationTestHelper.seedSkuMatchedProducts(
            brandsPosTester = brandsPosTester,
            numberOfProductPairs = 1,
            numberOfOptionPairsPerProduct = 1,
        ).faireProducts.single()

        val brandOrder = brandFaireInternalClient.createOrderWithDefaults(
            InternalBrandOrder(
                items = listOf(
                    InternalOrderItem(
                        brandPriceCents = 100_00L,
                        quantity = 1,
                        productToken = faireProduct.token,
                        productOptionToken = faireProduct.options.single().token,
                        discounts = listOf(buildPercentageBrandDiscount(10_00L)),
                    ),
                ),
                discounts = listOf(
                    InternalBrandDiscount(
                        token = Token.generate<BRAND_DISCOUNT>().id,
                        code = "SHIPFREE",
                        type = InternalBrandDiscount.DiscountType.FLAT_AMOUNT,
                        amount = moneyOf(0, CurrencyUnit.USD),
                        includesFreeShipping = true,
                    ),
                ),
                processingAt = clock.currentTimeMillis(),
            ),
        )

        clock.advance(2, TimeUnit.HOURS)
        brandsPosTester.runFaireBrandPullTasks()
        shopifyIntegrationTester.runPullTasks()

        settingsMutator.writeSingleValue(SHOPIFY_ORDER_LEVEL_DISCOUNT_CODE_ENABLED, true)
        val newOrder = convertToShopifyOrder(brandOrder.token!!)!!
        assertThat(newOrder.discountCodes.single()).isEqualTo(
            ShopifyOrder.DiscountCode(
                code = ConversionConstants.ITEM_LEVEL_DISCOUNT_CODE,
                amount = "10.00",
                type = ShopifyOrder.DiscountCode.Type.fixed_amount,
            ),
        )
    }

    @Test
    fun `blank order-level discount code falls back to the item-level label`() {
        val faireProduct = brandShopifyIntegrationTestHelper.seedSkuMatchedProducts(
            brandsPosTester = brandsPosTester,
            numberOfProductPairs = 1,
            numberOfOptionPairsPerProduct = 1,
        ).faireProducts.single()

        val brandOrder = brandFaireInternalClient.createOrderWithDefaults(
            InternalBrandOrder(
                items = listOf(
                    InternalOrderItem(
                        brandPriceCents = 100_00L,
                        quantity = 1,
                        productToken = faireProduct.token,
                        productOptionToken = faireProduct.options.single().token,
                        discounts = listOf(buildPercentageBrandDiscount(10_00L)),
                    ),
                ),
                discounts = listOf(
                    InternalBrandDiscount(
                        token = Token.generate<BRAND_DISCOUNT>().id,
                        code = "",
                        type = InternalBrandDiscount.DiscountType.PERCENTAGE,
                        amount = moneyOf(0, CurrencyUnit.USD),
                        bps = 10_00,
                        includesFreeShipping = false,
                    ),
                ),
                processingAt = clock.currentTimeMillis(),
            ),
        )

        clock.advance(2, TimeUnit.HOURS)
        brandsPosTester.runFaireBrandPullTasks()
        shopifyIntegrationTester.runPullTasks()

        settingsMutator.writeSingleValue(SHOPIFY_ORDER_LEVEL_DISCOUNT_CODE_ENABLED, true)
        val newOrder = convertToShopifyOrder(brandOrder.token!!)!!
        with(newOrder.discountCodes.single()) {
            assertThat(code).isEqualTo(ConversionConstants.ITEM_LEVEL_DISCOUNT_CODE)
            assertThat(code).doesNotStartWith(" + ")
        }
    }

    private fun buildPercentageBrandDiscount(bps: Long): InternalBrandDiscount {
        return InternalBrandDiscount(
            token = Token.generate<BRAND_DISCOUNT>().id,
            type = InternalBrandDiscount.DiscountType.PERCENTAGE,
            bps = bps,
        )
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
}
