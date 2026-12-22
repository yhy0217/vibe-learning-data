package com.faire.carts.actions

import com.faire.address.RetailerRegions
import com.faire.api.isBadRequest
import com.faire.brands.BrandEvent
import com.faire.carts.CoreCartSetting.MULTI_BRAND_ACTIONS_MAX_CHECKOUT_BRAND_COUNT
import com.faire.carts.FakeInternalCartSummaryServiceApi
import com.faire.carts.MembershipTestUtils
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.getAllCartItems
import com.faire.carts.issues.auto_resolution.AutoResolutionTask
import com.faire.carts.issues.auto_resolution.TestAutoResolutionTaskConfigWriter
import com.faire.carts.proto.CreateBrandCartReviewRequestEventRequest
import com.faire.carts.proto.GetCartListSummaryResponse
import com.faire.carts.retailers.RetailerUserTester
import com.faire.carts.retailers.toCartItemForUpdate
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.cache.CoreWireCacheTestUtils
import com.faire.core.cache.TestCoreWireCacheModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.isEqualToUSD
import com.faire.core.money.moneyOf
import com.faire.core.time.TestClock
import com.faire.localization.LocaleKey
import com.faire.localization.StringTranslator
import com.faire.orders.brand_orders.CoreBrandOrderSetting.BRAND_ORDER_MAXIMUM_V2
import com.faire.orders.brand_orders.CoreBrandOrderSetting.RETAILER_BRAND_ORDER_MAXIMUM_OVERRIDE
import com.faire.proto.carts.CartItemV2
import com.faire.proto.carts.FirstOrderIncentiveData
import com.faire.proto.carts.InternalCartSummaryResponse
import com.faire.proto.carts.UpdateCartRequestV2
import com.faire.proto.currency.CurrencyUnit
import com.faire.proto.data.Brand
import com.faire.proto.data.BrandDiscount
import com.faire.proto.data.FulfilledByFaireStatusType
import com.faire.proto.data.Product
import com.faire.retailers.insider.MembershipEligibility
import com.faire.settings.FulfilledByFaireSetting.FULFILLED_BY_FAIRE_RETAILER_EXPERIENCE_250710
import com.faire.settings.SettingsMutator
import com.faire.tasks.TestTaskRunner
import com.faire.test.ReusableModules
import com.faire.test.RunJobs
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatCode
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class GetCartListSummaryActionTest {
    @MiskTestModule
    val module = ReusableModules.combine(TestCartsAppModule(), TestCoreWireCacheModule)

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var stringTranslator: StringTranslator

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var membershipTestUtils: MembershipTestUtils

    @Inject
    private lateinit var internalCartSummaryServiceApi: FakeInternalCartSummaryServiceApi

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var wireCacheTestOperations: CoreWireCacheTestUtils

    @Inject
    private lateinit var autoResolutionTaskConfigWriter: TestAutoResolutionTaskConfigWriter

    @Inject
    private lateinit var taskRunner: TestTaskRunner

    private lateinit var retailerUser: RetailerUserTester

    @BeforeEach
    fun setup() {
        retailerUser = retailerUserTesterFactory.create()
    }

    @Test
    fun `title is populated correctly`() {
        val (brand1, product1, productOption1) = testSetupHelper.createProduct()
        val (brand2, product2, productOption2) = testSetupHelper.createProduct()

        val product1CartItems = retailerUser.addToCart(product1, productOption1, quantity = 10).getAllCartItems()
        internalCartSummaryServiceApi.setResponse(product1CartItems) {
            InternalCartSummaryResponse(brandTokensReadyToCheckout = listOf(brand1.token.id))
        }

        assertThat(retailerUser.getCartListSummary(listOf(brand1.token)).title)
            .isEqualTo("1 selected")
        assertThat(retailerUser.getCartListSummary(listOf(brand1.token, brand2.token)).title)
            .isEqualTo("2 selected")

        internalCartSummaryServiceApi.setResponse(product1CartItems) {
            InternalCartSummaryResponse(brandTokensReadyToCheckout = listOf(brand1.token.id))
        }
        assertThat(retailerUser.getCartListSummary().title)
            .isEqualTo("1 brand ready to checkout")

        internalCartSummaryServiceApi.setResponse(product1CartItems) {
            InternalCartSummaryResponse(brandTokensReadyToCheckout = listOf())
        }
        assertThat(retailerUser.getCartListSummary().title).isNull()

        val product2CartItems = retailerUser.addToCart(product2, productOption2, quantity = 10).getAllCartItems()

        // Test selectedBrandsCount == 0 with 2 brands ready to checkout
        internalCartSummaryServiceApi.setResponse(product1CartItems + product2CartItems) {
            InternalCartSummaryResponse(brandTokensReadyToCheckout = listOf(brand1.token.id, brand2.token.id))
        }
        assertThat(retailerUser.getCartListSummary().title).isEqualTo("2 brands ready to checkout")
    }

    @Test
    fun `title is localized`() {
        val frenchRetailer = retailerUserTesterFactory.create(localeKey = LocaleKey.FRENCH)

        val (brand1, product1, productOption1) = testSetupHelper.createProduct()
        val (brand2, _, _) = testSetupHelper.createProduct()

        val product1CartItems = frenchRetailer.addToCart(product1, productOption1, quantity = 10).getAllCartItems()
        internalCartSummaryServiceApi.setResponse(product1CartItems) {
            InternalCartSummaryResponse(brandTokensReadyToCheckout = listOf(brand1.token.id))
        }

        assertThat(frenchRetailer.getCartListSummary(listOf(brand1.token)).title)
            .isEqualTo(stringTranslator.get(LocaleKey.FRENCH, "cart_redesign.list_summary.summaryResponseTitle", 1))
        assertThat(frenchRetailer.getCartListSummary(listOf(brand1.token, brand2.token)).title)
            .isEqualTo(stringTranslator.get(LocaleKey.FRENCH, "cart_redesign.list_summary.summaryResponseTitle", 2))
    }

    @Test
    fun `subtitle is populated correctly`() {
        val (belowMinimumBrand, product1, productOption1) = testSetupHelper.createProduct()
        val (aboveMinimumBrand, product2, productOption2) = testSetupHelper.createProduct()
        // Assert that the brandOnVacation is not included in the ready to checkout count (Title),
        // Or the under minimum count (Subtitle)
        val (_, product3, productOption3) = testSetupHelper.createProduct(
            testSetupHelper.createBrand(
                vacationStartAt = clock.currentDateTime().minusDays((1)),
                vacationEndAt = clock.currentDateTime().plusDays(7),
            ),
        )

        val product1CartItems = retailerUser.addToCart(product1, productOption1, quantity = 10).getAllCartItems()
        val product2CartItems = retailerUser.addToCart(product2, productOption2, quantity = 10).getAllCartItems()
        retailerUser.addToCart(product3, productOption3, quantity = 10).getAllCartItems()

        // belowMinimumBrand is returned as ready to checkout because it has no minimum set yet.
        internalCartSummaryServiceApi.setResponse(product1CartItems + product2CartItems) {
            InternalCartSummaryResponse(brandTokensReadyToCheckout = listOf(aboveMinimumBrand.token.id, belowMinimumBrand.token.id))
        }

        with(retailerUser.getCartListSummary()) {
            assertThat(title).isEqualTo("2 brands ready to checkout")
            assertThat(subtitle).isNull()
        }

        testSetupHelper.updateBrand(belowMinimumBrand.token) { brandEvent ->
            brandEvent.copy(
                minimums = listOf(
                    Brand.Minimum(
                        retailerRegion = RetailerRegions.USA_RETAILER_REGION,
                        firstOrderMinimum = moneyOf(500_00, CurrencyUnit.USD),
                        reorderMinimum = moneyOf(500_00, CurrencyUnit.USD),
                    ),
                ),
            )
        }
        wireCacheTestOperations.clearAllCaches() // cart brands are cached

        // product1 cart items get filtered out before the internal API is called
        internalCartSummaryServiceApi.setResponse(product2CartItems) {
            InternalCartSummaryResponse(brandTokensReadyToCheckout = listOf(aboveMinimumBrand.token.id))
        }

        with(retailerUser.getCartListSummary()) {
            assertThat(title).isEqualTo("1 brand ready to checkout")
            assertThat(subtitle).isEqualTo("1 under minimum")
        }
    }

    @Test
    @RunJobs
    fun `subtitle includes brand carts with no positive quantity items as under minimum`() {
        autoResolutionTaskConfigWriter.createSyncConfig()

        val (belowMinimumBrand, belowMinimumProduct, belowMinimumProductOption) = testSetupHelper.createProduct()
        val (readyBrand, readyProduct, readyProductOption) = testSetupHelper.createProduct()

        retailerUser.addToCart(belowMinimumProduct, belowMinimumProductOption, quantity = 10)
        val readyCartItems = retailerUser.addToCart(readyProduct, readyProductOption, quantity = 10).getAllCartItems()

        testSetupHelper.updateBrand(belowMinimumBrand.token) { brandEvent ->
            brandEvent.copy(
                minimums = listOf(
                    Brand.Minimum(
                        retailerRegion = RetailerRegions.USA_RETAILER_REGION,
                        firstOrderMinimum = moneyOf(500_00, CurrencyUnit.USD),
                        reorderMinimum = moneyOf(500_00, CurrencyUnit.USD),
                    ),
                ),
            )
        }
        wireCacheTestOperations.clearAllCaches()

        testSetupHelper.updateProduct(belowMinimumProduct.token) {
            it.copy(lifecycleState = Product.LifecycleState.UNPUBLISHED)
        }
        taskRunner.runTask<AutoResolutionTask>()

        internalCartSummaryServiceApi.setResponse(readyCartItems) {
            InternalCartSummaryResponse(brandTokensReadyToCheckout = listOf(readyBrand.token.id))
        }

        with(retailerUser.getCartListSummary(listOf(belowMinimumBrand.token, readyBrand.token))) {
            assertThat(title).isEqualTo("2 selected")
            assertThat(subtitle).isEqualTo("1 under minimum")
            assertThat(checkoutButtonText).isEqualTo("Check out 1 brand")
            assertThat(brandTokensReadyToCheckout).containsExactly(readyBrand.token.id)
        }
    }

    @Test
    fun `subtitle is localized`() {
        val frenchRetailer = retailerUserTesterFactory.create(localeKey = LocaleKey.FRENCH)

        val (brand, product, productOption) = testSetupHelper.createProduct()

        frenchRetailer.addToCart(product, productOption, quantity = 5).getAllCartItems()

        assertThat(frenchRetailer.getCartListSummary(listOf(brand.token)).subtitle)
            .isEqualTo(stringTranslator.get(LocaleKey.FRENCH, "cart_redesign.list_summary.subtitle", 1))
    }

    @Test
    fun `allSelectedBrandCartsAreSavedForLater is populated correctly`() {
        val (brand1, product1, productOption1) = testSetupHelper.createProduct()
        val (brand2, product2, productOption2) = testSetupHelper.createProduct()

        val product1CartItems = retailerUser.addToCart(product1, productOption1, quantity = 10).getAllCartItems()
        val product2CartItems = retailerUser.addToCart(product2, productOption2, quantity = 10).getAllCartItems()

        internalCartSummaryServiceApi.setResponse(product1CartItems + product2CartItems) {
            InternalCartSummaryResponse(brandTokensReadyToCheckout = listOf(brand1.token.id, brand2.token.id))
        }

        assertThat(retailerUser.getCartListSummary().allSelectedBrandCartsAreSavedForLater).isFalse()

        retailerUser.updateBrandCartSavedForLater(brand1.token)
        assertThat(retailerUser.getCartListSummary().allSelectedBrandCartsAreSavedForLater).isFalse()

        retailerUser.updateBrandCartSavedForLater(brand2.token)
        assertThat(retailerUser.getCartListSummary().allSelectedBrandCartsAreSavedForLater).isTrue()
    }

    @Test
    fun `checkoutButtonText is populated correctly`() {
        val (brand1, product1, productOption1) = testSetupHelper.createProduct()
        val product1CartItems = retailerUser.addToCart(product1, productOption1, quantity = 10).getAllCartItems()

        internalCartSummaryServiceApi.setResponse(product1CartItems) {
            InternalCartSummaryResponse(brandTokensReadyToCheckout = listOf())
        }
        assertThat(retailerUser.getCartListSummary(listOf(brand1.token)).checkoutButtonText).isEqualTo("Check out")

        internalCartSummaryServiceApi.setResponse(product1CartItems) {
            InternalCartSummaryResponse(brandTokensReadyToCheckout = listOf(brand1.token.id))
        }
        assertThat(retailerUser.getCartListSummary(listOf(brand1.token)).checkoutButtonText).isEqualTo("Check out 1 brand")

        val (brand2, product2, productOption2) = testSetupHelper.createProduct()
        val product2CartItems = retailerUser.addToCart(product2, productOption2, quantity = 10).getAllCartItems()

        internalCartSummaryServiceApi.setResponse(product1CartItems + product2CartItems) {
            InternalCartSummaryResponse(brandTokensReadyToCheckout = listOf(brand1.token.id, brand2.token.id))
        }
        assertThat(retailerUser.getCartListSummary(listOf(brand1.token, brand2.token)).checkoutButtonText).isEqualTo("Check out 2 brands")
    }

    @Test
    fun `checkoutButtonText is localized`() {
        val frenchRetailer = retailerUserTesterFactory.create(localeKey = LocaleKey.FRENCH)

        val (brand, product, productOption) = testSetupHelper.createProduct()
        val cartItems = frenchRetailer.addToCart(product, productOption, quantity = 10).getAllCartItems()

        internalCartSummaryServiceApi.setResponse(cartItems) {
            InternalCartSummaryResponse(brandTokensReadyToCheckout = listOf(brand.token.id))
        }

        assertThat(frenchRetailer.getCartListSummary(listOf(brand.token)).checkoutButtonText)
            .isEqualTo(
                stringTranslator.get(LocaleKey.FRENCH, "cart_redesign.list_summary.checkoutButtonCtaText", mapOf("count" to 1)),
            )
    }

    @Test
    fun `promo message is populated correctly`() {
        val (brand, product, productOption) = testSetupHelper.createProduct()
        val cartItems = retailerUser.addToCart(product, productOption, quantity = 10).getAllCartItems()

        internalCartSummaryServiceApi.setResponse(cartItems) { InternalCartSummaryResponse(numPromosApplied = 0) }
        assertThat(retailerUser.getCartListSummary(listOf(brand.token)).promoText).isNull()

        internalCartSummaryServiceApi.setResponse(cartItems) { InternalCartSummaryResponse(numPromosApplied = 1) }
        assertThat(retailerUser.getCartListSummary(listOf(brand.token)).promoText).isEqualTo("Promo applied")

        internalCartSummaryServiceApi.setResponse(cartItems) { InternalCartSummaryResponse(firstOrderIncentiveBps = 12_34) }
        assertThat(retailerUser.getCartListSummary(listOf(brand.token)).promoText).isEqualTo("Welcome 12% off")

        internalCartSummaryServiceApi.setResponse(cartItems) { InternalCartSummaryResponse(numPromosApplied = 2) }
        assertThat(retailerUser.getCartListSummary(listOf(brand.token)).promoText).isEqualTo("2 promos applied")

        internalCartSummaryServiceApi.setResponse(cartItems) {
            // Ignore FOI if there are multiple promos
            InternalCartSummaryResponse(numPromosApplied = 2, firstOrderIncentiveBps = 12_34)
        }
        assertThat(retailerUser.getCartListSummary(listOf(brand.token)).promoText).isEqualTo("2 promos applied")
    }

    @Test
    fun `promo message is localized`() {
        val frenchRetailer = retailerUserTesterFactory.create(localeKey = LocaleKey.FRENCH)
        val (brand, product, productOption) = testSetupHelper.createProduct()
        val cartItems = frenchRetailer.addToCart(product, productOption, quantity = 10).getAllCartItems()

        internalCartSummaryServiceApi.setResponse(cartItems) { InternalCartSummaryResponse(numPromosApplied = 0) }
        assertThat(frenchRetailer.getCartListSummary(listOf(brand.token)).promoText).isNull()

        internalCartSummaryServiceApi.setResponse(cartItems) { InternalCartSummaryResponse(numPromosApplied = 1) }
        assertThat(frenchRetailer.getCartListSummary(listOf(brand.token)).promoText)
            .isEqualTo(stringTranslator.get(LocaleKey.FRENCH, "cart_redesign.list_summary.promo_message", mapOf("count" to 1)))

        internalCartSummaryServiceApi.setResponse(cartItems) { InternalCartSummaryResponse(firstOrderIncentiveBps = 12_34) }
        assertThat(frenchRetailer.getCartListSummary(listOf(brand.token)).promoText)
            .isEqualTo(stringTranslator.get(LocaleKey.FRENCH, "cart_redesign.list_summary.promo_message.foi", 12))

        internalCartSummaryServiceApi.setResponse(cartItems) { InternalCartSummaryResponse(numPromosApplied = 2) }
        assertThat(frenchRetailer.getCartListSummary(listOf(brand.token)).promoText)
            .isEqualTo(stringTranslator.get(LocaleKey.FRENCH, "cart_redesign.list_summary.promo_message", mapOf("count" to 2)))
    }

    @Test
    fun `promo message shows the tiered first order incentive progress`() {
        val (brand, product, productOption) = testSetupHelper.createProduct()
        val cartItems = retailerUser.addToCart(product, productOption, quantity = 10).getAllCartItems()

        fun tieredResponse(readyBrandCount: Int, numPromosApplied: Int = 0) = InternalCartSummaryResponse(
            brandTokensReadyToCheckout = List(readyBrandCount) { "brand$it" },
            numPromosApplied = numPromosApplied,
            firstOrderIncentiveBps = 50_00,
            firstOrderIncentiveData = FirstOrderIncentiveData(
                discountType = BrandDiscount.Type.TIERED_FOI_DISCOUNT,
                baseCap = moneyOf(100_00, CurrencyUnit.USD),
                gatedCap = moneyOf(150_00, CurrencyUnit.USD),
                minEligibleBrandCount = 3,
            ),
        )

        internalCartSummaryServiceApi.setResponse(cartItems) { tieredResponse(readyBrandCount = 1) }
        assertThat(retailerUser.getCartListSummary(listOf(brand.token)).promoText)
            .isEqualTo("Add 2 more brands to get an additional \$50 off")

        internalCartSummaryServiceApi.setResponse(cartItems) { tieredResponse(readyBrandCount = 2) }
        assertThat(retailerUser.getCartListSummary(listOf(brand.token)).promoText)
            .isEqualTo("Add 1 more brand to get an additional \$50 off")

        internalCartSummaryServiceApi.setResponse(cartItems) { tieredResponse(readyBrandCount = 3) }
        assertThat(retailerUser.getCartListSummary(listOf(brand.token)).promoText)
            .isEqualTo("You\u2019ve earned \$150 off!")

        internalCartSummaryServiceApi.setResponse(cartItems) { tieredResponse(readyBrandCount = 2, numPromosApplied = 2) }
        assertThat(retailerUser.getCartListSummary(listOf(brand.token)).promoText).isEqualTo("2 promos applied")
    }

    @Test
    fun `totals are correct`() {
        val (brand, product, productOption) = testSetupHelper.createProduct()
        val cartItems = retailerUser.addToCart(product, productOption, quantity = 10).getAllCartItems()

        internalCartSummaryServiceApi.setResponse(cartItems) {
            InternalCartSummaryResponse(
                total = moneyOf(10, CurrencyUnit.USD),
                totalAfterDiscounts = moneyOf(10, CurrencyUnit.USD),
            )
        }
        with(retailerUser.getCartListSummary(listOf(brand.token))) {
            assertThat(total).isEqualTo(moneyOf(10, CurrencyUnit.USD))
            assertThat(totalAfterDiscounts).isNull() // not shown if same as total
        }

        internalCartSummaryServiceApi.setResponse(cartItems) {
            InternalCartSummaryResponse(
                total = moneyOf(10, CurrencyUnit.USD),
                totalAfterDiscounts = moneyOf(8, CurrencyUnit.USD),
            )
        }
        with(retailerUser.getCartListSummary(listOf(brand.token))) {
            assertThat(total).isEqualTo(moneyOf(10, CurrencyUnit.USD))
            assertThat(totalAfterDiscounts).isEqualTo(moneyOf(8, CurrencyUnit.USD))
        }
    }

    @Test
    fun `Faire Source brand carts are excluded from summary for retailer enabled for Faire Source`() {
        // Create Faire Source retailer
        val fbfBenefitsRetailerUser = retailerUserTesterFactory.create()
        membershipTestUtils.enrollInInsider(fbfBenefitsRetailerUser.retailerToken, MembershipEligibility.NAM_V4_LOW)

        // Add Faire Source product to cart
        val fbfBenefitsBrand = testSetupHelper.createBrand(fulfilledByFaireStatus = FulfilledByFaireStatusType.ENROLLED_WITH_BENEFITS_US)
        val fbfBenefitsProduct = testSetupHelper.publishProduct(brandToken = fbfBenefitsBrand.token)
        val fbfBenefitsProductOption = testSetupHelper.createProductOption(fbfBenefitsProduct.token)
        fbfBenefitsRetailerUser.addToCart(fbfBenefitsProduct, fbfBenefitsProductOption, quantity = 10)

        // Add non Faire Source product to cart
        val (brand, product, productOption) = testSetupHelper.createProduct()
        val cartItems = fbfBenefitsRetailerUser.addToCart(product, productOption, quantity = 10).getAllCartItems()

        // Test mix of Faire Source and non Faire source brand carts
        internalCartSummaryServiceApi.setResponse(cartItems) {
            InternalCartSummaryResponse(
                total = moneyOf(10L, CurrencyUnit.USD),
                totalAfterDiscounts = moneyOf(10L, CurrencyUnit.USD),
            )
        }

        internalCartSummaryServiceApi.setResponse(cartItems) {
            InternalCartSummaryResponse(brandTokensReadyToCheckout = listOf(brand.token.id))
        }

        with(fbfBenefitsRetailerUser.getCartListSummary()) {
            assertThat(title).isEqualTo("1 brand ready to checkout")
            assertThat(brandTokensReadyToCheckout).containsExactly(brand.token.id)
            assertThat(total).isEqualToUSD(10L)
        }

        with(fbfBenefitsRetailerUser.getCartListSummary(listOf(brand.token, fbfBenefitsBrand.token))) {
            assertThat(title).isEqualTo("2 selected")
            assertThat(brandTokensReadyToCheckout).containsExactly(brand.token.id)
            assertThat(total).isEqualToUSD(10L)
        }

        // Test when only Faire Source brands in cart
        fbfBenefitsRetailerUser.removeBrandsFromCart(listOf(brand.token))
        with(fbfBenefitsRetailerUser.getCartListSummary()) {
            assertThat(title).isNull()
            assertThat(brandTokensReadyToCheckout).isEmpty()
            assertThat(total).isNull()
        }

        with(fbfBenefitsRetailerUser.getCartListSummary(listOf(fbfBenefitsBrand.token))) {
            assertThat(title).isNull()
            assertThat(brandTokensReadyToCheckout).isEmpty()
            assertThat(total).isNull()
        }
    }

    @Test
    fun `Faire Source brand carts are included in summary for retailer not enabled for Faire Source`() {
        settingsMutator.writeSingleValue(FULFILLED_BY_FAIRE_RETAILER_EXPERIENCE_250710, false)
        // Add Faire Source product to cart
        val fbfBenefitsBrand = testSetupHelper.createBrand(fulfilledByFaireStatus = FulfilledByFaireStatusType.ENROLLED_WITH_BENEFITS_US)
        val fbfBenefitsProduct = testSetupHelper.publishProduct(brandToken = fbfBenefitsBrand.token)
        val fbfBenefitsProductOption = testSetupHelper.createProductOption(
            fbfBenefitsProduct.token,
        )
        val faireSourceCartItems = retailerUser.addToCart(fbfBenefitsProduct, fbfBenefitsProductOption, quantity = 10).getAllCartItems()

        // Add non Faire Source product to cart
        val (brand, product, productOption) = testSetupHelper.createProduct()
        val nonFaireSourceCartItems = retailerUser.addToCart(product, productOption, quantity = 10).getAllCartItems()

        // Test mix of Faire Source and non Faire source brand carts
        val allCartItems = faireSourceCartItems + nonFaireSourceCartItems
        internalCartSummaryServiceApi.setResponse(allCartItems) {
            InternalCartSummaryResponse(
                total = moneyOf(10L, CurrencyUnit.USD),
                totalAfterDiscounts = moneyOf(10L, CurrencyUnit.USD),
            )
        }

        internalCartSummaryServiceApi.setResponse(allCartItems) {
            InternalCartSummaryResponse(brandTokensReadyToCheckout = listOf(brand.token.id, fbfBenefitsBrand.token.id))
        }

        with(retailerUser.getCartListSummary()) {
            assertThat(title).isEqualTo("2 brands ready to checkout")
            assertThat(brandTokensReadyToCheckout).containsExactlyInAnyOrder(brand.token.id, fbfBenefitsBrand.token.id)
            assertThat(total).isEqualToUSD(10L)
        }

        with(retailerUser.getCartListSummary(listOf(brand.token, fbfBenefitsBrand.token))) {
            assertThat(title).isEqualTo("2 selected")
            assertThat(brandTokensReadyToCheckout).containsExactlyInAnyOrder(brand.token.id, fbfBenefitsBrand.token.id)
            assertThat(total).isEqualToUSD(10L)
        }
    }

    @Test
    fun `automatic summary is capped at the default maximum brand count`() {
        val atCapCartItemsByBrandToken = addBrandCarts(retailerUser, 5)
        internalCartSummaryServiceApi.setResponse(atCapCartItemsByBrandToken.values.flatten()) {
            InternalCartSummaryResponse(brandTokensReadyToCheckout = atCapCartItemsByBrandToken.keys.map { it.id })
        }
        assertThat(retailerUser.getCartListSummary().title).isEqualTo("5 brands ready to checkout")

        val aboveCapRetailer = retailerUserTesterFactory.create()
        addBrandCarts(aboveCapRetailer, 6)
        assertThat(aboveCapRetailer.getCartListSummary().title).isNull()
    }

    @Test
    fun `throws bad request if more than MULTI_BRAND_ACTIONS_MAX_CHECKOUT_BRAND_COUNT brand tokens are provided`() {
        settingsMutator.writeSingleValue(MULTI_BRAND_ACTIONS_MAX_CHECKOUT_BRAND_COUNT, 100)

        assertThatCode { retailerUser.getCartListSummary(List(100) { Token.generate() }) }
            .doesNotThrowAnyException()

        assertThatThrownBy { retailerUser.getCartListSummary(List(101) { Token.generate() }) }
            .isBadRequest("Cannot request summary for more than 100 tokens")

        settingsMutator.writeSingleValue(MULTI_BRAND_ACTIONS_MAX_CHECKOUT_BRAND_COUNT, 200)

        assertThatCode { retailerUser.getCartListSummary(List(101) { Token.generate() }) }
            .doesNotThrowAnyException()
    }

    @Test
    fun `saved for later carts are included in the summary`() {
        val (brand, product, productOption) = testSetupHelper.createProduct()

        val cartItems = retailerUser.addToCart(product, productOption, quantity = 10).getAllCartItems()
        internalCartSummaryServiceApi.setResponse(cartItems) {
            InternalCartSummaryResponse(brandTokensReadyToCheckout = listOf(brand.token.id))
        }

        val updatedCart = retailerUser.updateCart(
            request = UpdateCartRequestV2(
                brandCarts = listOf(
                    UpdateCartRequestV2.BrandCartForUpdate(
                        brandToken = brand.token.id,
                        items = cartItems.map { it.toCartItemForUpdate() },
                        savedForLater = true,
                    ),
                ),
            ),
        )
        assertThat(updatedCart.brandCarts.single().savedForLater).isTrue()

        // No brand tokens provided -> SFL brand cart is still fetched
        assertThat(retailerUser.getCartListSummary().title).isEqualTo("1 brand ready to checkout")
    }

    @Test
    fun `brands below minimum are not included in the summary`() {
        val (brand, product, productOption) = testSetupHelper.createProduct()

        val cartItems = retailerUser.addToCart(product, productOption, quantity = 10).getAllCartItems()
        internalCartSummaryServiceApi.setResponse(cartItems) {
            InternalCartSummaryResponse(brandTokensReadyToCheckout = listOf(brand.token.id))
        }

        assertThat(retailerUser.getCartListSummary().brandTokensReadyToCheckout).containsExactly(brand.token.id)

        testSetupHelper.updateBrand(brand.token) { brandEvent ->
            brandEvent.copy(
                minimums = listOf(
                    Brand.Minimum(
                        retailerRegion = RetailerRegions.USA_RETAILER_REGION,
                        firstOrderMinimum = moneyOf(500_00, CurrencyUnit.USD),
                        reorderMinimum = moneyOf(500_00, CurrencyUnit.USD),
                    ),
                ),
            )
        }
        wireCacheTestOperations.clearAllCaches() // cart brands are cached

        assertThat(retailerUser.getCartListSummary()).isEqualTo(GetCartListSummaryResponse())
    }

    @Test
    fun `brands above maximum are not included in the summary`() {
        val (brand, product, productOption) = testSetupHelper.createProduct()

        val cartItems = retailerUser.addToCart(product, productOption, quantity = 10).getAllCartItems()
        internalCartSummaryServiceApi.setResponse(cartItems) {
            InternalCartSummaryResponse(brandTokensReadyToCheckout = listOf(brand.token.id))
        }

        settingsMutator.writeSingleValue(RETAILER_BRAND_ORDER_MAXIMUM_OVERRIDE, 0L)
        settingsMutator.writeSingleValue(BRAND_ORDER_MAXIMUM_V2, 100_00L)

        assertThat(retailerUser.getCartListSummary().brandTokensReadyToCheckout).containsExactly(brand.token.id)

        settingsMutator.writeSingleValue(BRAND_ORDER_MAXIMUM_V2, 1_00L)

        assertThat(retailerUser.getCartListSummary()).isEqualTo(GetCartListSummaryResponse())

        settingsMutator.writeSingleValue(RETAILER_BRAND_ORDER_MAXIMUM_OVERRIDE, 100_00L)

        assertThat(retailerUser.getCartListSummary().brandTokensReadyToCheckout).containsExactly(brand.token.id)
    }

    @Test
    fun `brands on vacation are not included in the summary`() {
        val (brand, product, productOption) = testSetupHelper.createProduct()

        val cartItems = retailerUser.addToCart(product, productOption, quantity = 10).getAllCartItems()
        internalCartSummaryServiceApi.setResponse(cartItems) {
            InternalCartSummaryResponse(brandTokensReadyToCheckout = listOf(brand.token.id))
        }

        assertThat(retailerUser.getCartListSummary().brandTokensReadyToCheckout).containsExactly(brand.token.id)

        testSetupHelper.updateBrand(brand.token) { brandEvent ->
            brandEvent.copy(
                vacation = BrandEvent.Vacation(
                    startDate = clock.currentDateTime().minusDays(1),
                    endDate = clock.currentDateTime().plusDays(1),
                ),
            )
        }
        wireCacheTestOperations.clearAllCaches() // cart brands are cached

        assertThat(retailerUser.getCartListSummary()).isEqualTo(GetCartListSummaryResponse())
    }

    @Test
    fun `brands needing review are not included in the summary`() {
        val (brand, product, productOption) = testSetupHelper.createProduct()

        val cartItems = retailerUser.addToCart(product, productOption, quantity = 10).getAllCartItems()
        internalCartSummaryServiceApi.setResponse(cartItems) {
            InternalCartSummaryResponse(brandTokensReadyToCheckout = listOf(brand.token.id))
        }

        val retailerSubUser = retailerUserTesterFactory.createSubUser(
            retailerToken = retailerUser.retailerToken,
            cartToken = retailerUser.cartToken,
        )

        retailerSubUser.createBrandCartReviewRequest(
            brandToken = brand.token.id,
            request = CreateBrandCartReviewRequestEventRequest(
                eventType = CreateBrandCartReviewRequestEventRequest.EventType.REQUEST_REVIEW,
                tokensOfAccountUsersRequestedForReview = listOf(retailerUser.accountUserToken.id),
            ),
        )

        assertThat(retailerUser.getCartListSummary().brandTokensReadyToCheckout).containsExactly(brand.token.id)
        assertThat(retailerSubUser.getCartListSummary()).isEqualTo(GetCartListSummaryResponse())
    }

    private fun addBrandCarts(
        retailerUser: RetailerUserTester,
        brandCount: Int,
    ): Map<Token<BRAND>, List<CartItemV2>> {
        return List(brandCount) {
            val (brand, product, productOption) = testSetupHelper.createProduct()
            brand.token to retailerUser.addToCart(product, productOption, quantity = 10).getAllCartItems()
        }.toMap()
    }
}
