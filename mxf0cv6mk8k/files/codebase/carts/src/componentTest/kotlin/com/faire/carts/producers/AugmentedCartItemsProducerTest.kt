package com.faire.carts.producers

import com.faire.carts.CartBrandFixture
import com.faire.carts.CartItemWithoutProductFieldsFixture
import com.faire.carts.CartProductForCartRetrievalFixture
import com.faire.carts.CartProductOptionForCartRetrievalFixture
import com.faire.carts.CartRetailerFixture
import com.faire.carts.CoreCartSetting.ENABLE_ONE_SHIPMENT_PER_SHIP_DATE_RETAILER_261103
import com.faire.carts.producers.AutoResolveCartItemIssuesProducer.AutoResolvedCartItemsWithoutProductFields
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.protos.cartItemToken
import com.faire.core.session.SessionDataProvider
import com.faire.core.time.Clock
import com.faire.core.time.TestClockModule
import com.faire.fbf.FaireFulfillmentEligibilityChecker
import com.faire.localization.NoopStringTranslatorModule
import com.faire.product.LeadTimeBounds
import com.faire.proto.data.CartItem
import com.faire.proto.data.FulfilledByFaireStatusType
import com.faire.proto.data.Membership
import com.faire.proto.data.MembershipBenefit
import com.faire.proto.data.ProductOption
import com.faire.retailers.insider.LeanMembership
import com.faire.settings.FulfilledByFaireSetting.FAIRE_SOURCE_LEAD_TIME_UPPER_BOUND_DAYS
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = false)
@TagProductArea(ProductArea.CART)
internal class AugmentedCartItemsProducerTest {
    private val faireFulfillmentEligibilityCheckerStub = mockk<FaireFulfillmentEligibilityChecker>()
    private val settingsStub = mockk<Settings> {
        every { get(FAIRE_SOURCE_LEAD_TIME_UPPER_BOUND_DAYS) } returns 3L
        every { get(any<Token<RETAILER>>(), ENABLE_ONE_SHIPMENT_PER_SHIP_DATE_RETAILER_261103) } returns false
    }
    private val sessionDataProviderStub = mockk<SessionDataProvider> {
        every { get() } returns null
    }

    @MiskTestModule
    private val module = object : KAbstractModule() {
        override fun configure() {
            install(NoopStringTranslatorModule)
            install(TestClockModule())
            bind<FaireFulfillmentEligibilityChecker>().toInstance(faireFulfillmentEligibilityCheckerStub)
            bind<Settings>().toInstance(settingsStub)
            bind<SessionDataProvider>().toInstance(sessionDataProviderStub)
        }
    }

    @Inject
    private lateinit var augmentedCartItemsProducer: AugmentedCartItemsProducer

    @Inject
    private lateinit var clock: Clock

    @Test
    fun `produces augmented cart items with expected ship date and issues`() {
        val productToken = Token.generate<PRODUCT>()
        val productOptionToken = Token.generate<PRODUCT_OPTION>()
        val brandToken = Token.generate<BRAND>()
        val retailerToken = Token.generate<RETAILER>()

        every { faireFulfillmentEligibilityCheckerStub.isFaireSourceEligibleRetailer(retailerToken) } returns false
        every { faireFulfillmentEligibilityCheckerStub.isFbfBenefitsBrandStatusType(any()) } returns false

        val cartItemWithoutProductFields = CartItemWithoutProductFieldsFixture.create(
            productToken = productToken,
            productOptionToken = productOptionToken,
            brandToken = brandToken,
            quantity = 10L,
        )

        val product = CartProductForCartRetrievalFixture.create(
            token = productToken,
            allowSalesWhenOutOfStock = true,
        )

        val productOption = CartProductOptionForCartRetrievalFixture.create(
            token = productOptionToken,
            expectedShipDate = clock.currentDateTime().plusDays(20).millis,
            expectedShipWindowDays = 7,
            orderabilityType = ProductOption.OrderabilityType.PREORDER,
        )

        val brand = CartBrandFixture.create(token = brandToken)

        val result = augmentedCartItemsProducer.produces(
            autoResolvedCartItemsWithoutProductFields = AutoResolvedCartItemsWithoutProductFields(listOf(cartItemWithoutProductFields)),
            cartProducts = mapOf(productToken to product),
            cartProductLeadTimes = mapOf(),
            cartProductOptions = mapOf(productOptionToken to productOption),
            cartBrands = mapOf(brandToken to brand),
            requestedShipDates = mapOf(),
            cartRetailer = CartRetailerFixture.create(token = retailerToken),
            productPromoPriceCalculator = null,
            isFaireSourceEligibleRetailer = false,
        )

        with(result.single()) {
            assertThat(this.token).isEqualTo(cartItemWithoutProductFields.cartItemToken.id)
            assertThat(this.brandToken).isEqualTo(brand.token.id)
            assertThat(this.productToken).isEqualTo(product.token.id)
            assertThat(this.productOptionToken).isEqualTo(productOption.token.id)
            assertThat(this.quantity).isEqualTo(10)
            assertThat(this.allowSalesWhenOutOfStock).isTrue()
            assertThat(this.expectedShipDate).isEqualTo(clock.currentDateTime().plusDays(20).millis)
            assertThat(this.expectedShipWindowDays).isEqualTo(7)
            assertThat(this.cartItemIssues).isEmpty()
            assertThat(this.groupName).isEqualTo("cart.ships:2016-01-21T00:00:00.000Z")
        }
    }

    @Test
    fun `groupName reflects max of brand and product lead time override`() {
        val productToken = Token.generate<PRODUCT>()
        val productOptionToken = Token.generate<PRODUCT_OPTION>()
        val brandToken = Token.generate<BRAND>()
        val retailerToken = Token.generate<RETAILER>()

        every { faireFulfillmentEligibilityCheckerStub.isFaireSourceEligibleRetailer(retailerToken) } returns false
        every { faireFulfillmentEligibilityCheckerStub.isFbfBenefitsBrandStatusType(any()) } returns false

        val cartItemWithoutProductFields = CartItemWithoutProductFieldsFixture.create(
            productToken = productToken,
            productOptionToken = productOptionToken,
            brandToken = brandToken,
            quantity = 1L,
        )

        val product = CartProductForCartRetrievalFixture.create(token = productToken, brandToken = brandToken)

        // No expectedShipWindowDays so the calculator-driven groupName is used.
        val productOption = CartProductOptionForCartRetrievalFixture.create(
            token = productOptionToken,
            expectedShipDate = null,
            expectedShipWindowDays = null,
            orderabilityType = ProductOption.OrderabilityType.IMMEDIATE,
        )

        val brand = CartBrandFixture.create(
            token = brandToken,
            lowerBoundLeadTimeDays = 2L,
            upperBoundLeadTimeDays = 4L,
        )

        val result = augmentedCartItemsProducer.produces(
            autoResolvedCartItemsWithoutProductFields = AutoResolvedCartItemsWithoutProductFields(listOf(cartItemWithoutProductFields)),
            cartProducts = mapOf(productToken to product),
            cartProductLeadTimes = mapOf(
                productToken to LeadTimeBounds(lowerBoundLeadTimeDays = 6L, upperBoundLeadTimeDays = 9L),
            ),
            cartProductOptions = mapOf(productOptionToken to productOption),
            cartBrands = mapOf(brandToken to brand),
            requestedShipDates = mapOf(),
            cartRetailer = CartRetailerFixture.create(token = retailerToken),
            productPromoPriceCalculator = null,
            isFaireSourceEligibleRetailer = false,
        )

        // max(brand [2,4], override [6,9]) = [6,9]
        assertThat(result.single().groupName).isEqualTo("cart.lead_time.range:6:9")
    }

    @Test
    fun `sets groupName to FBF message when brand cart has FBF benefits`() {
        val productToken = Token.generate<PRODUCT>()
        val productOptionToken = Token.generate<PRODUCT_OPTION>()
        val brandToken = Token.generate<BRAND>()
        val retailerToken = Token.generate<RETAILER>()

        every { faireFulfillmentEligibilityCheckerStub.isFaireSourceEligibleRetailer(retailerToken) } returns true
        every {
            faireFulfillmentEligibilityCheckerStub.isFbfBenefitsBrandStatusType(FulfilledByFaireStatusType.ENROLLED_WITH_BENEFITS_US)
        } returns true

        val cartItemWithoutProductFields = CartItemWithoutProductFieldsFixture.create(
            productToken = productToken,
            productOptionToken = productOptionToken,
            brandToken = brandToken,
            quantity = 10L,
        )

        val product = CartProductForCartRetrievalFixture.create(
            token = productToken,
            allowSalesWhenOutOfStock = true,
        )

        val productOption = CartProductOptionForCartRetrievalFixture.create(
            token = productOptionToken,
            expectedShipDate = clock.currentDateTime().plusDays(20).millis,
            expectedShipWindowDays = 7,
            orderabilityType = ProductOption.OrderabilityType.PREORDER,
        )

        val brand = CartBrandFixture.create(
            token = brandToken,
            upperBoundLeadTimeDays = 5L,
            fulfilledByFaireStatus = FulfilledByFaireStatusType.ENROLLED_WITH_BENEFITS_US,
        )

        val insiderMembership = LeanMembership(
            token = Token.generate(),
            membershipVersion = 123L,
            state = Membership.State.ACTIVE,
            createdAt = 1234567890L,
            currentPeriodStartAt = 1234567890L,
            currentPeriodEndAt = 1234567890L,
            active = true,
            type = Membership.Type.SELECT,
            membershipBenefit = MembershipBenefit(
                localFreeShippingType = MembershipBenefit.LocalFreeShippingType.LOCAL_FREE_SHIPPING_ALL,
                xbFreeShippingType = MembershipBenefit.XBFreeShippingType.XB_FREE_SHIPPING_ALL,
            ),
        )
        val retailer = CartRetailerFixture.create(token = retailerToken, insiderMemberships = listOf(insiderMembership))

        val result = augmentedCartItemsProducer.produces(
            autoResolvedCartItemsWithoutProductFields = AutoResolvedCartItemsWithoutProductFields(listOf(cartItemWithoutProductFields)),
            cartProducts = mapOf(productToken to product),
            cartProductLeadTimes = mapOf(),
            cartProductOptions = mapOf(productOptionToken to productOption),
            cartBrands = mapOf(brandToken to brand),
            requestedShipDates = mapOf(),
            cartRetailer = retailer,
            productPromoPriceCalculator = null,
            isFaireSourceEligibleRetailer = true,
        )

        // Presale items with expectedShipDate should preserve their individual groupName, even in FBF carts
        assertThat(result.single().groupName).isEqualTo("cart.ships:2016-01-21T00:00:00.000Z")
        assertThat(result.single().faireSourceCustomLeadTime).isFalse()
    }

    @Test
    fun `faire source item with lead time override exceeding program upper bound gets its own groupName and marker`() {
        val productToken = Token.generate<PRODUCT>()
        val productOptionToken = Token.generate<PRODUCT_OPTION>()
        val brandToken = Token.generate<BRAND>()
        val retailerToken = Token.generate<RETAILER>()

        every { faireFulfillmentEligibilityCheckerStub.isFaireSourceEligibleRetailer(retailerToken) } returns true
        every {
            faireFulfillmentEligibilityCheckerStub.isFbfBenefitsBrandStatusType(FulfilledByFaireStatusType.ENROLLED_WITH_BENEFITS_US)
        } returns true

        val cartItemWithoutProductFields = CartItemWithoutProductFieldsFixture.create(
            productToken = productToken,
            productOptionToken = productOptionToken,
            brandToken = brandToken,
            quantity = 4L,
        )

        val product = CartProductForCartRetrievalFixture.create(token = productToken, brandToken = brandToken)

        val productOption = CartProductOptionForCartRetrievalFixture.create(
            token = productOptionToken,
            expectedShipDate = null,
            expectedShipWindowDays = null,
            orderabilityType = ProductOption.OrderabilityType.IMMEDIATE,
        )

        val brand = CartBrandFixture.create(
            token = brandToken,
            lowerBoundLeadTimeDays = 1L,
            upperBoundLeadTimeDays = 3L,
            fulfilledByFaireStatus = FulfilledByFaireStatusType.ENROLLED_WITH_BENEFITS_US,
        )

        val result = augmentedCartItemsProducer.produces(
            autoResolvedCartItemsWithoutProductFields = AutoResolvedCartItemsWithoutProductFields(listOf(cartItemWithoutProductFields)),
            cartProducts = mapOf(productToken to product),
            cartProductLeadTimes = mapOf(
                productToken to LeadTimeBounds(lowerBoundLeadTimeDays = 5L, upperBoundLeadTimeDays = 9L),
            ),
            cartProductOptions = mapOf(productOptionToken to productOption),
            cartBrands = mapOf(brandToken to brand),
            requestedShipDates = mapOf(),
            cartRetailer = CartRetailerFixture.create(token = retailerToken),
            productPromoPriceCalculator = null,
            isFaireSourceEligibleRetailer = true,
        )

        with(result.single()) {
            assertThat(groupName).isEqualTo("cart.lead_time.range:5:9")
            assertThat(faireSourceCustomLeadTime).isTrue()
        }
    }

    @Test
    fun `faire source item with lead time override within program upper bound keeps program groupName`() {
        val productToken = Token.generate<PRODUCT>()
        val productOptionToken = Token.generate<PRODUCT_OPTION>()
        val brandToken = Token.generate<BRAND>()
        val retailerToken = Token.generate<RETAILER>()

        every { faireFulfillmentEligibilityCheckerStub.isFaireSourceEligibleRetailer(retailerToken) } returns true
        every {
            faireFulfillmentEligibilityCheckerStub.isFbfBenefitsBrandStatusType(FulfilledByFaireStatusType.ENROLLED_WITH_BENEFITS_US)
        } returns true

        val cartItemWithoutProductFields = CartItemWithoutProductFieldsFixture.create(
            productToken = productToken,
            productOptionToken = productOptionToken,
            brandToken = brandToken,
            quantity = 4L,
        )

        val product = CartProductForCartRetrievalFixture.create(token = productToken, brandToken = brandToken)

        val productOption = CartProductOptionForCartRetrievalFixture.create(
            token = productOptionToken,
            expectedShipDate = null,
            expectedShipWindowDays = null,
            orderabilityType = ProductOption.OrderabilityType.IMMEDIATE,
        )

        val brand = CartBrandFixture.create(
            token = brandToken,
            lowerBoundLeadTimeDays = 1L,
            upperBoundLeadTimeDays = 3L,
            fulfilledByFaireStatus = FulfilledByFaireStatusType.ENROLLED_WITH_BENEFITS_US,
        )

        val result = augmentedCartItemsProducer.produces(
            autoResolvedCartItemsWithoutProductFields = AutoResolvedCartItemsWithoutProductFields(listOf(cartItemWithoutProductFields)),
            cartProducts = mapOf(productToken to product),
            cartProductLeadTimes = mapOf(
                productToken to LeadTimeBounds(lowerBoundLeadTimeDays = 1L, upperBoundLeadTimeDays = 3L),
            ),
            cartProductOptions = mapOf(productOptionToken to productOption),
            cartBrands = mapOf(brandToken to brand),
            requestedShipDates = mapOf(),
            cartRetailer = CartRetailerFixture.create(token = retailerToken),
            productPromoPriceCalculator = null,
            isFaireSourceEligibleRetailer = true,
        )

        with(result.single()) {
            assertThat(groupName).isEqualTo("cart.lead_time.fulfilled_by_faire:fulfilled_by_faire.faire_source.product_name:3")
            assertThat(faireSourceCustomLeadTime).isFalse()
        }
    }

    @Test
    fun `faire source item with shorter lead time override replaces the program groupName`() {
        val productToken = Token.generate<PRODUCT>()
        val productOptionToken = Token.generate<PRODUCT_OPTION>()
        val brandToken = Token.generate<BRAND>()
        val retailerToken = Token.generate<RETAILER>()

        every { faireFulfillmentEligibilityCheckerStub.isFaireSourceEligibleRetailer(retailerToken) } returns true
        every {
            faireFulfillmentEligibilityCheckerStub.isFbfBenefitsBrandStatusType(FulfilledByFaireStatusType.ENROLLED_WITH_BENEFITS_US)
        } returns true

        val cartItemWithoutProductFields = CartItemWithoutProductFieldsFixture.create(
            productToken = productToken,
            productOptionToken = productOptionToken,
            brandToken = brandToken,
            quantity = 4L,
        )

        val product = CartProductForCartRetrievalFixture.create(token = productToken, brandToken = brandToken)

        val productOption = CartProductOptionForCartRetrievalFixture.create(
            token = productOptionToken,
            expectedShipDate = null,
            expectedShipWindowDays = null,
            orderabilityType = ProductOption.OrderabilityType.IMMEDIATE,
        )

        val brand = CartBrandFixture.create(
            token = brandToken,
            lowerBoundLeadTimeDays = 1L,
            upperBoundLeadTimeDays = 3L,
            fulfilledByFaireStatus = FulfilledByFaireStatusType.ENROLLED_WITH_BENEFITS_US,
        )

        val result = augmentedCartItemsProducer.produces(
            autoResolvedCartItemsWithoutProductFields = AutoResolvedCartItemsWithoutProductFields(listOf(cartItemWithoutProductFields)),
            cartProducts = mapOf(productToken to product),
            cartProductLeadTimes = mapOf(
                productToken to LeadTimeBounds(lowerBoundLeadTimeDays = 1L, upperBoundLeadTimeDays = 2L),
            ),
            cartProductOptions = mapOf(productOptionToken to productOption),
            cartBrands = mapOf(brandToken to brand),
            requestedShipDates = mapOf(),
            cartRetailer = CartRetailerFixture.create(token = retailerToken),
            productPromoPriceCalculator = null,
            isFaireSourceEligibleRetailer = true,
        )

        with(result.single()) {
            assertThat(groupName).isEqualTo("cart.lead_time.range:1:2")
            assertThat(faireSourceCustomLeadTime).isTrue()
        }
    }

    @Test
    fun `preserves individual groupName for presale items in FBF brands to allow separate shipment groups`() {
        val regularProductToken = Token.generate<PRODUCT>()
        val regularProductOptionToken = Token.generate<PRODUCT_OPTION>()
        val presaleProductToken = Token.generate<PRODUCT>()
        val presaleProductOptionToken = Token.generate<PRODUCT_OPTION>()
        val brandToken = Token.generate<BRAND>()
        val retailerToken = Token.generate<RETAILER>()

        every { faireFulfillmentEligibilityCheckerStub.isFaireSourceEligibleRetailer(retailerToken) } returns true
        every {
            faireFulfillmentEligibilityCheckerStub.isFbfBenefitsBrandStatusType(FulfilledByFaireStatusType.ENROLLED_WITH_BENEFITS_US)
        } returns true

        val regularCartItem = CartItemWithoutProductFieldsFixture.create(
            productToken = regularProductToken,
            productOptionToken = regularProductOptionToken,
            brandToken = brandToken,
            quantity = 5L,
        )

        val presaleCartItem = CartItemWithoutProductFieldsFixture.create(
            productToken = presaleProductToken,
            productOptionToken = presaleProductOptionToken,
            brandToken = brandToken,
            quantity = 3L,
        )

        val regularProduct = CartProductForCartRetrievalFixture.create(
            token = regularProductToken,
            allowSalesWhenOutOfStock = true,
        )

        val presaleProduct = CartProductForCartRetrievalFixture.create(
            token = presaleProductToken,
            allowSalesWhenOutOfStock = true,
        )

        val regularProductOption = CartProductOptionForCartRetrievalFixture.create(
            token = regularProductOptionToken,
            expectedShipDate = null, // Regular item ships ASAP
            expectedShipWindowDays = null,
            orderabilityType = ProductOption.OrderabilityType.IMMEDIATE,
        )

        val presaleProductOption = CartProductOptionForCartRetrievalFixture.create(
            token = presaleProductOptionToken,
            expectedShipDate = clock.currentDateTime().plusDays(30).millis, // Presale item ships in 30 days
            expectedShipWindowDays = 5,
            orderabilityType = ProductOption.OrderabilityType.PREORDER,
        )

        val brand = CartBrandFixture.create(
            token = brandToken,
            upperBoundLeadTimeDays = 3L,
            fulfilledByFaireStatus = FulfilledByFaireStatusType.ENROLLED_WITH_BENEFITS_US,
        )

        val insiderMembership = LeanMembership(
            token = Token.generate(),
            membershipVersion = 123L,
            state = Membership.State.ACTIVE,
            createdAt = 1234567890L,
            currentPeriodStartAt = 1234567890L,
            currentPeriodEndAt = 1234567890L,
            active = true,
            type = Membership.Type.SELECT,
            membershipBenefit = MembershipBenefit(
                localFreeShippingType = MembershipBenefit.LocalFreeShippingType.LOCAL_FREE_SHIPPING_ALL,
                xbFreeShippingType = MembershipBenefit.XBFreeShippingType.XB_FREE_SHIPPING_ALL,
            ),
        )
        val retailer = CartRetailerFixture.create(token = retailerToken, insiderMemberships = listOf(insiderMembership))

        val result = augmentedCartItemsProducer.produces(
            autoResolvedCartItemsWithoutProductFields = AutoResolvedCartItemsWithoutProductFields(listOf(regularCartItem, presaleCartItem)),
            cartProducts = mapOf(regularProductToken to regularProduct, presaleProductToken to presaleProduct),
            cartProductLeadTimes = mapOf(),
            cartProductOptions = mapOf(
                regularProductOptionToken to regularProductOption,
                presaleProductOptionToken to presaleProductOption,
            ),
            cartBrands = mapOf(brandToken to brand),
            requestedShipDates = mapOf(),
            cartRetailer = retailer,
            productPromoPriceCalculator = null,
            isFaireSourceEligibleRetailer = true,
        )

        assertThat(result).hasSize(2)
        // Find regular and presale items in the result
        val regularResult = result.firstOrNull { it.productToken == regularProductToken.id }!!
        val presaleResult = result.firstOrNull { it.productToken == presaleProductToken.id }!!

        // Regular item should have FBF groupName
        assertThat(regularResult.groupName).isEqualTo("cart.lead_time.fulfilled_by_faire:fulfilled_by_faire.faire_source.product_name:3")
        // Presale item should preserve its individual groupName based on ship date, not the unified FBF groupName
        // This allows presale items to be in separate shipment groups
        assertThat(presaleResult.groupName).isEqualTo("cart.ships:2016-01-31T00:00:00.000Z")
    }

    @Test
    fun `a started preorder keeps its window until it ends`() {
        val startedPreorder = producePreorderItem(shipInDays = -5, windowDays = 20, keepsStartedPreorderWindows = true)

        with(startedPreorder) {
            assertThat(preordered).isTrue()
            assertThat(expectedShipDate).isEqualTo(clock.currentDateTime().minusDays(5).millis)
            assertThat(expectedShipWindowDays).isEqualTo(20)
            assertThat(groupName).isEqualTo("cart.ships:2015-12-27T00:00:00.000Z")
        }
    }

    @Test
    fun `a started preorder ships ASAP when its window is not kept`() {
        val startedPreorder = producePreorderItem(shipInDays = -5, windowDays = 20, keepsStartedPreorderWindows = false)

        with(startedPreorder) {
            assertThat(expectedShipWindowDays).isNull()
            assertThat(groupName).isEqualTo("brand_page.filter.preorder.ships_asap")
        }
    }

    @Test
    fun `a preorder whose window has ended ships ASAP`() {
        val endedPreorder = producePreorderItem(shipInDays = -30, windowDays = 20, keepsStartedPreorderWindows = true)

        with(endedPreorder) {
            assertThat(expectedShipWindowDays).isNull()
            assertThat(groupName).isEqualTo("brand_page.filter.preorder.ships_asap")
        }
    }

    private fun producePreorderItem(shipInDays: Int, windowDays: Long, keepsStartedPreorderWindows: Boolean): CartItem {
        val productToken = Token.generate<PRODUCT>()
        val productOptionToken = Token.generate<PRODUCT_OPTION>()
        val brandToken = Token.generate<BRAND>()
        val retailerToken = Token.generate<RETAILER>()

        every { faireFulfillmentEligibilityCheckerStub.isFbfBenefitsBrandStatusType(any()) } returns false
        every { settingsStub.get(retailerToken, ENABLE_ONE_SHIPMENT_PER_SHIP_DATE_RETAILER_261103) } returns keepsStartedPreorderWindows

        return augmentedCartItemsProducer.produces(
            autoResolvedCartItemsWithoutProductFields = AutoResolvedCartItemsWithoutProductFields(
                listOf(
                    CartItemWithoutProductFieldsFixture.create(
                        productToken = productToken,
                        productOptionToken = productOptionToken,
                        brandToken = brandToken,
                        quantity = 1L,
                    ),
                ),
            ),
            cartProducts = mapOf(productToken to CartProductForCartRetrievalFixture.create(token = productToken)),
            cartProductLeadTimes = mapOf(),
            cartProductOptions = mapOf(
                productOptionToken to CartProductOptionForCartRetrievalFixture.create(
                    token = productOptionToken,
                    expectedShipDate = clock.currentDateTime().plusDays(shipInDays).millis,
                    expectedShipWindowDays = windowDays,
                    orderabilityType = ProductOption.OrderabilityType.PREORDER,
                ),
            ),
            cartBrands = mapOf(brandToken to CartBrandFixture.create(token = brandToken)),
            requestedShipDates = mapOf(),
            cartRetailer = CartRetailerFixture.create(token = retailerToken),
            productPromoPriceCalculator = null,
            isFaireSourceEligibleRetailer = false,
        ).single()
    }
}
