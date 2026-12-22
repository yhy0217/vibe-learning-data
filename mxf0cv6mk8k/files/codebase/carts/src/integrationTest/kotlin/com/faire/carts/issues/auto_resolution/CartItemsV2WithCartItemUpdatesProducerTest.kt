package com.faire.carts.issues.auto_resolution

import com.faire.brands.BrandEvent
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.getSingleCartItem
import com.faire.carts.issues.auto_resolution.ResolutionType.ITEM_REMOVED
import com.faire.carts.issues.auto_resolution.ResolutionType.PRICE_UPDATED
import com.faire.carts.issues.auto_resolution.ResolutionType.QUANTITY_UPDATED
import com.faire.carts.issues.auto_resolution.ResolutionType.TESTER_REMOVED
import com.faire.carts.producers.CartItemsV2WithCartItemUpdatesProducer
import com.faire.carts.producers.CartsPersistenceTestHelper
import com.faire.carts.retailers.RetailerUserTester
import com.faire.carts.test.ProductBuilder
import com.faire.carts.v2.CartRetailer
import com.faire.carts.v2.CartRetailerLoader
import com.faire.carts.validators.FreeDisplayCartItemsBulkValidator.DataLoader.ProductBasedCollectionForDisplayValidation
import com.faire.common.Token
import com.faire.common.TokenType.BRAND_CART
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toJodaCurrencyUnit
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.session.RequestInformation.Companion.LOCALE_OVERRIDE_HEADER_NAME
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.enrichment.products.producers.BackInStockUserSubscriptionTileStatus
import com.faire.enrichment.products.producers.BackInStockUserSubscriptionTileStatus.CAN_SUBSCRIBE_ON_TILE
import com.faire.enrichment.products.producers.BackInStockUserSubscriptionTileStatus.INELIGIBLE
import com.faire.enrichment.products.producers.BackInStockUserSubscriptionTileStatus.SUBSCRIBED
import com.faire.jobqueue.TestJobPublisher
import com.faire.localization.CurrencyLocaleKey
import com.faire.localization.LocaleKey.Companion.FRENCH
import com.faire.localization.MoneyFormatter
import com.faire.localization.StringTranslator
import com.faire.money.MoneyChanger
import com.faire.proto.carts.CartItemV2
import com.faire.proto.carts.CartItemV2.CartItemUpdate.CartItemUpdateCtaType
import com.faire.proto.carts.CartItemV2.CartItemUpdate.CartItemUpdateCtaType.SUBSCRIBED_TO_NOTIFICATIONS
import com.faire.proto.carts.CartItemV2.CartItemUpdate.CartItemUpdateCtaType.SUBSCRIBE_TO_NOTIFICATIONS
import com.faire.proto.currency.CurrencyUnit
import com.faire.proto.currency.CurrencyUnit.CAD
import com.faire.proto.currency.CurrencyUnit.USD
import com.faire.proto.data.CartItemIssue
import com.faire.proto.data.CartItemIssue.Reason.ALCOHOL_RESTRICTED_REGION
import com.faire.proto.data.CartItemIssue.Reason.CATEGORY_RESTRICTED_REGION
import com.faire.proto.data.CartItemIssue.Reason.CUSTOMIZATION_INACTIVE
import com.faire.proto.data.CartItemIssue.Reason.DISPLAY_PRODUCT_NOT_AVAILABLE
import com.faire.proto.data.CartItemIssue.Reason.MISSING_CUSTOMIZATION
import com.faire.proto.data.CartItemIssue.Reason.PREORDER_RESTRICTED_UNVERIFIED_RETAILER
import com.faire.proto.data.CartItemIssue.Reason.PRE_PACK_DEACTIVATED
import com.faire.proto.data.CartItemIssue.Reason.PRE_PACK_MISSING_COLLECTION_ID
import com.faire.proto.data.CartItemIssue.Reason.PRODUCT_DEACTIVATED
import com.faire.proto.data.CartItemIssue.Reason.PRODUCT_OUT_OF_STOCK
import com.faire.proto.data.CartItemIssue.Reason.REGION_RESTRICTED_ITEM
import com.faire.proto.data.CartItemIssue.Reason.RETAILER_PLATFORM_RESTRICTED_ITEM
import com.faire.proto.data.CartItemIssue.Reason.STALE_TESTER_PRESENT
import com.faire.proto.data.CartItemIssue.Reason.TESTER_WITH_STALE_PRICE
import com.faire.proto.data.FaireMoney
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.MethodSource

private val FRENCH_HEADERS = mapOf(LOCALE_OVERRIDE_HEADER_NAME to "fr")

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class CartItemsV2WithCartItemUpdatesProducerTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    @Inject
    private lateinit var stringTranslator: StringTranslator

    @Inject
    private lateinit var cartsPersistenceTestHelper: CartsPersistenceTestHelper

    @Inject
    private lateinit var cartItemsV2WithCartItemUpdatesProducer: CartItemsV2WithCartItemUpdatesProducer

    @Inject
    private lateinit var cartRetailerLoader: CartRetailerLoader

    @Inject
    private lateinit var moneyChanger: MoneyChanger

    @Inject
    private lateinit var moneyFormatter: MoneyFormatter

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    private lateinit var retailer: RetailerUserTester
    private lateinit var cartRetailer: CartRetailer
    private lateinit var brand: BrandEvent
    private lateinit var singleCartItemList: List<CartItemV2>
    private lateinit var brandCartToken: Token<BRAND_CART>

    @BeforeEach
    fun setup() {
        retailer = retailerUserTesterFactory.create()
        cartRetailer = cartRetailerLoader.loadCartRetailer(retailer.retailerToken)

        brand = testSetupHelper.createBrand()

        val product = productBuilderProvider.get().build(brand)
        val cart = retailer.addToCart(product)

        singleCartItemList = listOf(cart.getSingleCartItem())
        brandCartToken = cart.brandCarts.single().token!!.toToken()
    }

    @Test
    fun `can get product deactivated resolution record`() {
        createResolutionRecord(PRODUCT_DEACTIVATED, ITEM_REMOVED)
        with(getProducedCartItemUpdate()) {
            assertThat(message).isEqualTo("No longer available")
            assertThat(reason).isEqualTo(PRODUCT_DEACTIVATED)
            assertThat(resolutionType).isEqualTo(ITEM_REMOVED.toProtoResolutionType())
            assertThat(cta).isNull()
        }
        assertThat(getLocalizedProducedMessage()).isEqualTo(stringTranslator.get(FRENCH, "cart_redesign.item_issue.product_deactivated"))
    }

    @Test
    fun `can get missing prepack resolution record`() {
        createResolutionRecord(PRE_PACK_MISSING_COLLECTION_ID, ITEM_REMOVED)
        with(getProducedCartItemUpdate()) {
            assertThat(message).isEqualTo("No longer sold as an individual unit")
            assertThat(reason).isEqualTo(PRE_PACK_MISSING_COLLECTION_ID)
            assertThat(resolutionType).isEqualTo(ITEM_REMOVED.toProtoResolutionType())
            assertThat(cta).isNull()
        }
        assertThat(getLocalizedProducedMessage()).isEqualTo(stringTranslator.get(FRENCH, "cart_redesign.item_issue.pre_pack_missing"))
    }

    @Test
    fun `can get deactivated prepack resolution record`() {
        createResolutionRecord(PRE_PACK_DEACTIVATED, ITEM_REMOVED)
        with(getProducedCartItemUpdate()) {
            assertThat(message).isEqualTo("Prepack was deactivated")
            assertThat(reason).isEqualTo(PRE_PACK_DEACTIVATED)
            assertThat(resolutionType).isEqualTo(ITEM_REMOVED.toProtoResolutionType())
            assertThat(cta).isNull()
        }
        assertThat(getLocalizedProducedMessage()).isEqualTo(stringTranslator.get(FRENCH, "cart_redesign.item_issue.pre_pack_deactivated"))
    }

    @Test
    fun `can get prepack composition changed resolution record`() {
        createResolutionRecord(CartItemIssue.Reason.PRE_PACK_COMPOSITION_CHANGED, ITEM_REMOVED)
        val singleCartItemListOverride = singleCartItemList.map { it.copy(styleGroupName = "1-2-1") }

        with(getProducedCartItemUpdate(singleCartItemListOverride)) {
            assertThat(message).isEqualTo("Prepack was changed to 1-2-1")
            assertThat(reason).isEqualTo(CartItemIssue.Reason.PRE_PACK_COMPOSITION_CHANGED)
            assertThat(resolutionType).isEqualTo(ITEM_REMOVED.toProtoResolutionType())
            assertThat(cta).isNull()
        }
        assertThat(getLocalizedProducedMessage(singleCartItemListOverride))
            .isEqualTo(stringTranslator.get(FRENCH, "cart_redesign.item_issue.pre_pack_composition_changed", "1-2-1"))
    }

    @Test
    fun `can get retailer platform restricted resolution record`() {
        createResolutionRecord(RETAILER_PLATFORM_RESTRICTED_ITEM, ITEM_REMOVED)
        with(getProducedCartItemUpdate()) {
            assertThat(message).isEqualTo("Brand is not available for social sellers")
            assertThat(reason).isEqualTo(RETAILER_PLATFORM_RESTRICTED_ITEM)
            assertThat(resolutionType).isEqualTo(ITEM_REMOVED.toProtoResolutionType())
            assertThat(cta).isNull()
        }
        assertThat(getLocalizedProducedMessage()).isEqualTo(stringTranslator.get(FRENCH, "cart_redesign.item_issue.retailer_platform_restricted_item"))
    }

    @Test
    fun `can get retailer region restricted resolution record`() {
        createResolutionRecord(REGION_RESTRICTED_ITEM, ITEM_REMOVED)
        with(getProducedCartItemUpdate()) {
            assertThat(message).isEqualTo("Brand does not sell in your region")
            assertThat(reason).isEqualTo(REGION_RESTRICTED_ITEM)
            assertThat(resolutionType).isEqualTo(ITEM_REMOVED.toProtoResolutionType())
            assertThat(cta).isNull()
        }
        assertThat(getLocalizedProducedMessage()).isEqualTo(stringTranslator.get(FRENCH, "cart_redesign.item_issue.region_restricted_item"))
    }

    @Test
    fun `can get alcohol restricted resolution record`() {
        createResolutionRecord(ALCOHOL_RESTRICTED_REGION, ITEM_REMOVED)
        with(getProducedCartItemUpdate()) {
            assertThat(message).isEqualTo("Alcohol is not available in your country")
            assertThat(reason).isEqualTo(ALCOHOL_RESTRICTED_REGION)
            assertThat(resolutionType).isEqualTo(ITEM_REMOVED.toProtoResolutionType())
            assertThat(cta).isNull()
        }
        assertThat(getLocalizedProducedMessage()).isEqualTo(stringTranslator.get(FRENCH, "cart_redesign.item_issue.alcohol_restricted_region"))
    }

    @Test
    fun `can get category restricted resolution record`() {
        createResolutionRecord(CATEGORY_RESTRICTED_REGION, ITEM_REMOVED)
        with(getProducedCartItemUpdate(taxonomyName = "Coffee")) {
            assertThat(message).isEqualTo("(Coffee) items are not available in your country")
            assertThat(reason).isEqualTo(CATEGORY_RESTRICTED_REGION)
            assertThat(resolutionType).isEqualTo(ITEM_REMOVED.toProtoResolutionType())
            assertThat(cta).isNull()
        }
        assertThat(getLocalizedProducedMessage(taxonomyName = "Coffee"))
            .isEqualTo(stringTranslator.get(FRENCH, "cart_redesign.item_issue.category_restricted_item", "Coffee"))
    }

    @Test
    fun `can get stale tester resolution record`() {
        createResolutionRecord(STALE_TESTER_PRESENT, TESTER_REMOVED)
        with(getProducedCartItemUpdate()) {
            assertThat(message).isEqualTo("Tester no longer available")
            assertThat(reason).isEqualTo(STALE_TESTER_PRESENT)
            assertThat(resolutionType).isEqualTo(TESTER_REMOVED.toProtoResolutionType())
            assertThat(cta).isNull()
        }
        assertThat(getLocalizedProducedMessage()).isEqualTo(stringTranslator.get(FRENCH, "cart_redesign.item_issue.stale_tester_present"))
    }

    @ParameterizedTest
    @MethodSource("currencyUnits")
    fun `can get stale tester price resolution record`(currencyUnit: CurrencyUnit) {
        retailer.setCurrency(currencyUnit.toJodaCurrencyUnit())
        cartRetailer = cartRetailerLoader.loadCartRetailer(retailer.retailerToken)
        val originalTesterPrice = moneyOf(10_00L, USD)
        val newTesterPrice = moneyOf(20_00L, USD)

        val singleCartItemListOverride = singleCartItemList.map { it.copy(testerPrice = newTesterPrice) }

        createResolutionRecord(TESTER_WITH_STALE_PRICE, PRICE_UPDATED, CartItemIssueMetadata(originalTesterPrice = originalTesterPrice))
        with(getProducedCartItemUpdate(singleCartItemListOverride)) {
            assertThat(message).isEqualTo("Price of tester changed from ${getLocalizedMoney(originalTesterPrice, currencyUnit)} to ${getLocalizedMoney(newTesterPrice, currencyUnit)}")
            assertThat(reason).isEqualTo(TESTER_WITH_STALE_PRICE)
            assertThat(resolutionType).isEqualTo(PRICE_UPDATED.toProtoResolutionType())
            assertThat(cta).isNull()
        }

        val frenchCurrencyLocaleKey = CurrencyLocaleKey.getCurrencyLocaleKeyFor(FRENCH)
        assertThat(getLocalizedProducedMessage(singleCartItemListOverride))
            .isEqualTo(
                stringTranslator.get(
                    FRENCH,
                    "cart_redesign.item_issue.tester_with_stale_price",
                    getLocalizedMoney(originalTesterPrice, currencyUnit, frenchCurrencyLocaleKey),
                    getLocalizedMoney(newTesterPrice, currencyUnit, frenchCurrencyLocaleKey),
                ),
            )
    }

    @Test
    fun `stale tester price resolution record is filtered and cleanup job is published when testerPrice is null`() {
        val originalTesterPrice = moneyOf(10_00L, USD)
        createResolutionRecord(TESTER_WITH_STALE_PRICE, PRICE_UPDATED, CartItemIssueMetadata(originalTesterPrice = originalTesterPrice))
        val singleCartItemListOverride = singleCartItemList.map { it.copy(testerPrice = null) }
        val cartItemToken = singleCartItemList.single().token!!.toToken<CART_ITEM>()

        val itemUpdates = retailer.inSession {
            cartItemsV2WithCartItemUpdatesProducer.produces(
                cartRetailer = cartRetailer,
                cartItems = singleCartItemListOverride,
                backInStockNotificationStatusByProductToken = mapOf(),
                filteredTaxonomyNameByProductToken = mapOf(),
                freeDisplayDataByProductToken = mapOf(),
                unavailableCartItemUpdates = mapOf(),
            ).single().itemUpdates
        }

        assertThat(itemUpdates).isEmpty()

        val publishedJobs = jobPublisher.takePublishedJobs<MarkStaleCartItemResolutionAsDeletableJob>()
        assertThat(publishedJobs).hasSize(1)
        with(publishedJobs.single()) {
            assertThat(this.cartItemToken).isEqualTo(cartItemToken)
            assertThat(reason).isEqualTo(TESTER_WITH_STALE_PRICE)
        }
    }

    @ParameterizedTest
    @MethodSource("currencyUnits")
    fun `can get stale price resolution record`(currencyUnit: CurrencyUnit) {
        retailer.setCurrency(currencyUnit.toJodaCurrencyUnit())
        cartRetailer = cartRetailerLoader.loadCartRetailer(retailer.retailerToken)
        val originalPrice = moneyOf(10_00L, USD)
        val newPrice = moneyOf(20_00L, USD)

        val singleCartItemListOverride = singleCartItemList.map { it.copy(price = newPrice) }

        createResolutionRecord(CartItemIssue.Reason.STALE_PRICE, PRICE_UPDATED, CartItemIssueMetadata(originalPrice = originalPrice))
        with(getProducedCartItemUpdate(singleCartItemListOverride)) {
            assertThat(message).isEqualTo("Price changed from ${getLocalizedMoney(originalPrice, currencyUnit)} to ${getLocalizedMoney(newPrice, currencyUnit)}")
            assertThat(reason).isEqualTo(CartItemIssue.Reason.STALE_PRICE)
            assertThat(resolutionType).isEqualTo(PRICE_UPDATED.toProtoResolutionType())
            assertThat(cta).isNull()
        }

        val frenchCurrencyLocaleKey = CurrencyLocaleKey.getCurrencyLocaleKeyFor(FRENCH)
        assertThat(getLocalizedProducedMessage(singleCartItemListOverride))
            .isEqualTo(
                stringTranslator.get(
                    FRENCH,
                    "cart_redesign.item_issue.stale_price",
                    getLocalizedMoney(originalPrice, currencyUnit, frenchCurrencyLocaleKey),
                    getLocalizedMoney(newPrice, currencyUnit, frenchCurrencyLocaleKey),
                ),
            )
    }

    @ParameterizedTest
    @MethodSource("backInStockStatuses")
    fun `can get product out of stock resolution record`(
        backInStockNotificationStatus: BackInStockUserSubscriptionTileStatus?,
        expectedCtaType: CartItemUpdateCtaType?,
    ) {
        createResolutionRecord(PRODUCT_OUT_OF_STOCK, ITEM_REMOVED)
        with(getProducedCartItemUpdate(backInStockNotificationStatus = backInStockNotificationStatus)) {
            assertThat(message).isEqualTo("Out of stock")
            assertThat(reason).isEqualTo(PRODUCT_OUT_OF_STOCK)
            assertThat(resolutionType).isEqualTo(ITEM_REMOVED.toProtoResolutionType())
            assertThat(cta).isEqualTo(expectedCtaType)
        }
        assertThat(getLocalizedProducedMessage(backInStockNotificationStatus = backInStockNotificationStatus))
            .isEqualTo(stringTranslator.get(FRENCH, "cart.item_issue.product_out_of_stock_v2"))
    }

    @Test
    fun `will not set CTA on non out of stock resolution records`() {
        createResolutionRecord(PRODUCT_DEACTIVATED, ITEM_REMOVED)
        with(getProducedCartItemUpdate(backInStockNotificationStatus = CAN_SUBSCRIBE_ON_TILE)) {
            assertThat(message).isEqualTo("No longer available")
            assertThat(reason).isEqualTo(PRODUCT_DEACTIVATED)
            assertThat(resolutionType).isEqualTo(ITEM_REMOVED.toProtoResolutionType())
            assertThat(cta).isNull()
        }
    }

    @Test
    fun `can get invalid moq resolution record`() {
        createResolutionRecord(CartItemIssue.Reason.INVALID_MOQ, QUANTITY_UPDATED)
        val singleCartItemListOverride = singleCartItemList.map { it.copy(minOrderQuantity = 7) }

        with(getProducedCartItemUpdate(singleCartItemListOverride)) {
            assertThat(message).isEqualTo("Minimum quantity changed to 7")
            assertThat(reason).isEqualTo(CartItemIssue.Reason.INVALID_MOQ)
            assertThat(resolutionType).isEqualTo(QUANTITY_UPDATED.toProtoResolutionType())
            assertThat(cta).isNull()
        }
        assertThat(getLocalizedProducedMessage(singleCartItemListOverride)).isEqualTo(stringTranslator.get(FRENCH, "cart_redesign.item_issue.invalid_moq", 7))
    }

    @Test
    fun `can get invalid moq open sizing resolution record`() {
        createResolutionRecord(CartItemIssue.Reason.INVALID_MOQ_OPEN_SIZING, ITEM_REMOVED)
        val singleCartItemListOverride = singleCartItemList.map { it.copy(minOrderQuantity = 7) }

        with(getProducedCartItemUpdate(singleCartItemListOverride)) {
            assertThat(message).isEqualTo("Minimum quantity changed to 7")
            assertThat(reason).isEqualTo(CartItemIssue.Reason.INVALID_MOQ_OPEN_SIZING)
            assertThat(resolutionType).isEqualTo(ITEM_REMOVED.toProtoResolutionType())
            assertThat(cta).isNull()
        }
        assertThat(getLocalizedProducedMessage(singleCartItemListOverride)).isEqualTo(stringTranslator.get(FRENCH, "cart_redesign.item_issue.invalid_moq", 7))
    }

    @Test
    fun `can get invalid unit multiplier resolution record`() {
        createResolutionRecord(CartItemIssue.Reason.INVALID_UNIT_MULTIPLIER, QUANTITY_UPDATED)
        val singleCartItemListOverride = singleCartItemList.map { it.copy(unitMultiplier = 7) }

        with(getProducedCartItemUpdate(singleCartItemListOverride)) {
            assertThat(message).isEqualTo("Case size changed to 7")
            assertThat(reason).isEqualTo(CartItemIssue.Reason.INVALID_UNIT_MULTIPLIER)
            assertThat(resolutionType).isEqualTo(QUANTITY_UPDATED.toProtoResolutionType())
            assertThat(cta).isNull()
        }
        assertThat(getLocalizedProducedMessage(singleCartItemListOverride)).isEqualTo(stringTranslator.get(FRENCH, "cart_redesign.item_issue.invalid_unit_multiplier", 7))
    }

    @Test
    fun `can get insufficient quantity resolution record`() {
        createResolutionRecord(CartItemIssue.Reason.INSUFFICIENT_STOCK, QUANTITY_UPDATED)
        // Set quantity=10 but availableUnits=7 to verify we use availableUnits for the message
        val singleCartItemListOverride = singleCartItemList.map { it.copy(quantity = 10, availableUnits = 7) }

        with(getProducedCartItemUpdate(singleCartItemListOverride)) {
            assertThat(message).isEqualTo("Maximum quantity changed to 7")
            assertThat(reason).isEqualTo(CartItemIssue.Reason.INSUFFICIENT_STOCK)
            assertThat(resolutionType).isEqualTo(QUANTITY_UPDATED.toProtoResolutionType())
            assertThat(cta).isNull()
        }
        assertThat(getLocalizedProducedMessage(singleCartItemListOverride)).isEqualTo(stringTranslator.get(FRENCH, "cart_redesign.item_issue.insufficient_stock", 7))
    }

    @Test
    fun `insufficient stock resolution record is filtered and cleanup job is published when availableUnits is null`() {
        createResolutionRecord(CartItemIssue.Reason.INSUFFICIENT_STOCK, QUANTITY_UPDATED)
        val singleCartItemListOverride = singleCartItemList.map { it.copy(quantity = 7, availableUnits = null) }
        val cartItemToken = singleCartItemList.single().token!!.toToken<CART_ITEM>()

        val itemUpdates = retailer.inSession {
            cartItemsV2WithCartItemUpdatesProducer.produces(
                cartRetailer = cartRetailer,
                cartItems = singleCartItemListOverride,
                backInStockNotificationStatusByProductToken = mapOf(),
                filteredTaxonomyNameByProductToken = mapOf(),
                freeDisplayDataByProductToken = mapOf(),
                unavailableCartItemUpdates = mapOf(),
            ).single().itemUpdates
        }

        assertThat(itemUpdates).isEmpty()

        val publishedJobs = jobPublisher.takePublishedJobs<MarkStaleCartItemResolutionAsDeletableJob>()
        assertThat(publishedJobs).hasSize(1)
        with(publishedJobs.single()) {
            assertThat(this.cartItemToken).isEqualTo(cartItemToken)
            assertThat(reason).isEqualTo(CartItemIssue.Reason.INSUFFICIENT_STOCK)
        }
    }

    @Test
    fun `can get inactive customization resolution record`() {
        createResolutionRecord(CUSTOMIZATION_INACTIVE, ITEM_REMOVED)
        with(getProducedCartItemUpdate()) {
            assertThat(message).isEqualTo("Selected customization is no longer active")
            assertThat(reason).isEqualTo(CUSTOMIZATION_INACTIVE)
            assertThat(resolutionType).isEqualTo(ITEM_REMOVED.toProtoResolutionType())
            assertThat(cta).isNull()
        }
        assertThat(getLocalizedProducedMessage()).isEqualTo(stringTranslator.get(FRENCH, "cart_redesign.item_issue.inactive_customization"))
    }

    @Test
    fun `can get missing customization resolution record`() {
        createResolutionRecord(MISSING_CUSTOMIZATION, ITEM_REMOVED)
        with(getProducedCartItemUpdate()) {
            assertThat(message).isEqualTo("Now requires a customization")
            assertThat(reason).isEqualTo(MISSING_CUSTOMIZATION)
            assertThat(resolutionType).isEqualTo(ITEM_REMOVED.toProtoResolutionType())
            assertThat(cta).isNull()
        }
        assertThat(getLocalizedProducedMessage()).isEqualTo(stringTranslator.get(FRENCH, "cart_redesign.item_issue.missing_customization"))
    }

    @Test
    fun `can get preorder disallowed resolution record`() {
        createResolutionRecord(PREORDER_RESTRICTED_UNVERIFIED_RETAILER, ITEM_REMOVED)
        with(getProducedCartItemUpdate()) {
            assertThat(message).isEqualTo("No longer available")
            assertThat(reason).isEqualTo(PREORDER_RESTRICTED_UNVERIFIED_RETAILER)
            assertThat(resolutionType).isEqualTo(ITEM_REMOVED.toProtoResolutionType())
            assertThat(cta).isNull()
        }
        assertThat(getLocalizedProducedMessage()).isEqualTo(stringTranslator.get(FRENCH, "cart_redesign.item_issue.product_deactivated"))
    }

    @ParameterizedTest
    @MethodSource("currencyUnits")
    fun `can get display product under minimum resolution record`(currencyUnit: CurrencyUnit) {
        retailer.setCurrency(currencyUnit.toJodaCurrencyUnit())
        cartRetailer = cartRetailerLoader.loadCartRetailer(retailer.retailerToken)
        val displayMinimum = moneyOf(20_00L, USD)

        createResolutionRecord(CartItemIssue.Reason.DISPLAY_PRODUCT_UNDER_MINIMUM, ITEM_REMOVED)
        with(getProducedCartItemUpdate(displayMinimum = displayMinimum)) {
            assertThat(message).isEqualTo("Display only available when ${getLocalizedMoney(displayMinimum, currencyUnit)} or more from the collection is in cart")
            assertThat(reason).isEqualTo(CartItemIssue.Reason.DISPLAY_PRODUCT_UNDER_MINIMUM)
            assertThat(resolutionType).isEqualTo(ITEM_REMOVED.toProtoResolutionType())
            assertThat(cta).isNull()
        }
        assertThat(getLocalizedProducedMessage(displayMinimum = displayMinimum))
            .isEqualTo(
                stringTranslator.get(
                    FRENCH,
                    "cart_redesign.item_issue.display_under_minimum",
                    getLocalizedMoney(displayMinimum, currencyUnit, CurrencyLocaleKey.getCurrencyLocaleKeyFor(FRENCH)),
                ),
            )
    }

    @Test
    fun `can get display not available resolution record`() {
        createResolutionRecord(DISPLAY_PRODUCT_NOT_AVAILABLE, ITEM_REMOVED)
        with(getProducedCartItemUpdate()) {
            assertThat(message).isEqualTo("Display no longer available")
            assertThat(reason).isEqualTo(DISPLAY_PRODUCT_NOT_AVAILABLE)
            assertThat(resolutionType).isEqualTo(ITEM_REMOVED.toProtoResolutionType())
            assertThat(cta).isNull()
        }
        assertThat(getLocalizedProducedMessage()).isEqualTo(stringTranslator.get(FRENCH, "cart_redesign.item_issue.display_no_longer_available"))
    }

    @Test
    fun `when multiple updates with ITEM_REMOVED present, only show ITEM_REMOVED updates`() {
        createResolutionRecord(PRODUCT_DEACTIVATED, ITEM_REMOVED)
        createResolutionRecord(STALE_TESTER_PRESENT, TESTER_REMOVED)
        createResolutionRecord(CartItemIssue.Reason.INVALID_MOQ, QUANTITY_UPDATED)

        val updates = retailer.inSession {
            cartItemsV2WithCartItemUpdatesProducer.produces(
                cartRetailer = cartRetailer,
                cartItems = singleCartItemList,
                backInStockNotificationStatusByProductToken = mapOf(),
                filteredTaxonomyNameByProductToken = mapOf(),
                freeDisplayDataByProductToken = mapOf(),
                unavailableCartItemUpdates = mapOf(),
            ).single().itemUpdates
        }

        assertThat(updates).hasSize(1)
        with(updates.single()) {
            assertThat(reason).isEqualTo(PRODUCT_DEACTIVATED)
            assertThat(resolutionType).isEqualTo(ITEM_REMOVED.toProtoResolutionType())
        }
    }

    @Test
    fun `when multiple updates with TESTER_REMOVED but no ITEM_REMOVED, show all updates`() {
        createResolutionRecord(STALE_TESTER_PRESENT, TESTER_REMOVED)
        createResolutionRecord(CartItemIssue.Reason.INVALID_MOQ, QUANTITY_UPDATED)
        createResolutionRecord(CartItemIssue.Reason.INVALID_UNIT_MULTIPLIER, QUANTITY_UPDATED)

        val updates = retailer.inSession {
            cartItemsV2WithCartItemUpdatesProducer.produces(
                cartRetailer = cartRetailer,
                cartItems = singleCartItemList,
                backInStockNotificationStatusByProductToken = mapOf(),
                filteredTaxonomyNameByProductToken = mapOf(),
                freeDisplayDataByProductToken = mapOf(),
                unavailableCartItemUpdates = mapOf(),
            ).single().itemUpdates
        }

        assertThat(updates).hasSize(3)
        assertThat(updates.map { it.reason }).containsExactlyInAnyOrder(
            STALE_TESTER_PRESENT,
            CartItemIssue.Reason.INVALID_MOQ,
            CartItemIssue.Reason.INVALID_UNIT_MULTIPLIER,
        )
    }

    @Test
    fun `when multiple updates without any removal, show all updates`() {
        createResolutionRecord(CartItemIssue.Reason.INVALID_MOQ, QUANTITY_UPDATED)
        createResolutionRecord(CartItemIssue.Reason.INVALID_UNIT_MULTIPLIER, QUANTITY_UPDATED)

        val updates = retailer.inSession {
            cartItemsV2WithCartItemUpdatesProducer.produces(
                cartRetailer = cartRetailer,
                cartItems = singleCartItemList,
                backInStockNotificationStatusByProductToken = mapOf(),
                filteredTaxonomyNameByProductToken = mapOf(),
                freeDisplayDataByProductToken = mapOf(),
                unavailableCartItemUpdates = mapOf(),
            ).single().itemUpdates
        }

        assertThat(updates).hasSize(2)
        assertThat(updates.map { it.reason }).containsExactlyInAnyOrder(
            CartItemIssue.Reason.INVALID_MOQ,
            CartItemIssue.Reason.INVALID_UNIT_MULTIPLIER,
        )
    }

    @Test
    fun `when multiple ITEM_REMOVED updates, show all ITEM_REMOVED updates`() {
        createResolutionRecord(PRODUCT_DEACTIVATED, ITEM_REMOVED)
        createResolutionRecord(REGION_RESTRICTED_ITEM, ITEM_REMOVED)
        createResolutionRecord(STALE_TESTER_PRESENT, TESTER_REMOVED)

        val updates = retailer.inSession {
            cartItemsV2WithCartItemUpdatesProducer.produces(
                cartRetailer = cartRetailer,
                cartItems = singleCartItemList,
                backInStockNotificationStatusByProductToken = mapOf(),
                filteredTaxonomyNameByProductToken = mapOf(),
                freeDisplayDataByProductToken = mapOf(),
                unavailableCartItemUpdates = mapOf(),
            ).single().itemUpdates
        }

        assertThat(updates).hasSize(2)
        assertThat(updates.map { it.reason }).containsExactlyInAnyOrder(
            PRODUCT_DEACTIVATED,
            REGION_RESTRICTED_ITEM,
        )
    }

    private fun createResolutionRecord(
        reason: CartItemIssue.Reason,
        type: ResolutionType,
        metadata: CartItemIssueMetadata? = null,
    ) {
        cartsPersistenceTestHelper.createDbCartItemIssueResolution(
            brandCartToken = brandCartToken,
            cartItemToken = singleCartItemList.single().token!!.toToken(),
            reason = reason,
            type = type,
            metadata = metadata,
        )
    }

    private fun getLocalizedMoney(
        money: FaireMoney,
        currencyUnit: CurrencyUnit,
        currencyLocaleKey: CurrencyLocaleKey = CurrencyLocaleKey.USA_ENGLISH,
    ): String {
        val convertedMoney = moneyChanger.convert(money, currencyUnit.toJodaCurrencyUnit())
        return moneyFormatter.formatWithLocale(currencyLocaleKey, convertedMoney)
    }

    private fun getProducedCartItemUpdate(
        singleCartItemListOverride: List<CartItemV2>? = null,
        displayMinimum: FaireMoney? = null,
        backInStockNotificationStatus: BackInStockUserSubscriptionTileStatus? = null,
        taxonomyName: String? = null,
    ): CartItemV2.CartItemUpdate {
        val actualSingleCartItemList = singleCartItemListOverride ?: singleCartItemList
        val pbcData = displayMinimum?.let { actualMinimum ->
            ProductBasedCollectionForDisplayValidation(
                collectionProductTokens = setOf(),
                freeDisplayMinimumAmount = actualMinimum,
                isFreeDisplayPromoActive = true,
            )
        }
        val productToken = actualSingleCartItemList.single().productToken!!.toToken<PRODUCT>()

        return retailer.inSession {
            cartItemsV2WithCartItemUpdatesProducer.produces(
                cartRetailer = cartRetailer,
                cartItems = actualSingleCartItemList,
                backInStockNotificationStatusByProductToken = backInStockNotificationStatus?.let { mapOf(productToken to it) } ?: mapOf(),
                filteredTaxonomyNameByProductToken = taxonomyName?.let { mapOf(productToken to it) } ?: mapOf(),
                freeDisplayDataByProductToken = pbcData?.let { mapOf(productToken to it) } ?: mapOf(),
                unavailableCartItemUpdates = mapOf(),
            ).single().itemUpdates.single()
        }
    }

    private fun getLocalizedProducedMessage(
        singleCartItemListOverride: List<CartItemV2>? = null,
        displayMinimum: FaireMoney? = null,
        backInStockNotificationStatus: BackInStockUserSubscriptionTileStatus? = null,
        taxonomyName: String? = null,
    ): String? {
        return actionScopedRequestInformationProvider.withRequestInformationOverride(headers = FRENCH_HEADERS) {
            getProducedCartItemUpdate(singleCartItemListOverride, displayMinimum, backInStockNotificationStatus, taxonomyName).message
        }
    }

    companion object {
        @JvmStatic
        fun currencyUnits(): List<Arguments> = listOf(USD, CAD).map { Arguments.of(it) }

        @JvmStatic
        fun backInStockStatuses(): List<Arguments> {
            return listOf(
                Arguments.of(CAN_SUBSCRIBE_ON_TILE, SUBSCRIBE_TO_NOTIFICATIONS),
                Arguments.of(SUBSCRIBED, SUBSCRIBED_TO_NOTIFICATIONS),
                Arguments.of(INELIGIBLE, null),
                Arguments.of(null, null),
            )
        }
    }
}
