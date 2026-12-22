package com.faire.carts.actions

import com.faire.address.Country
import com.faire.address.GeoConstraints.USA_GEOCONSTRAINT
import com.faire.brands.BrandEvent
import com.faire.capabilities.RetailerTeamConfiguration
import com.faire.carts.CartSetting.MOBILE_FS_CART_BRAND_LEVEL_INTERACTIONS_260722
import com.faire.carts.CoreCartSetting.ENABLE_SAVE_FOR_LATER_FAIRE_SOURCE_260203
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.issues.auto_resolution.AutoResolutionTask
import com.faire.carts.issues.auto_resolution.TestAutoResolutionTaskConfigWriter
import com.faire.carts.proto.CreateFaireSourceCartReviewRequest
import com.faire.carts.retailers.RetailerUserTester
import com.faire.catalogs.products.ProductEvent
import com.faire.catalogs.products.ProductOptionEvent
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.TokenType.IMAGE
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.isEqualToCAD
import com.faire.core.money.isEqualToUSD
import com.faire.core.money.moneyOf
import com.faire.core.time.TestClock
import com.faire.localization.StringTranslator
import com.faire.proto.carts.BatchUpdateCartItemSelectedRequest
import com.faire.proto.carts.BrandCartV2
import com.faire.proto.carts.CartItemV2
import com.faire.proto.carts.UpdateCartRequestV2
import com.faire.proto.data.FulfilledByFaireStatusType
import com.faire.proto.data.Image
import com.faire.proto.data.Product.LifecycleState.UNPUBLISHED
import com.faire.proto.data.Product.State.SALES_PAUSED
import com.faire.proto.data.ProductOption
import com.faire.settings.SettingsMutator
import com.faire.tasks.TestTaskRunner
import com.faire.test.RunJobs
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.joda.money.CurrencyUnit.USD
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

@MiskTest(startService = true)
@TagProductArea(ProductArea.FAIRE_SOURCE)
internal class GetFaireSourceCartActionTest {
    @MiskTestModule
    private val module = TestCartsAppModule()

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var taskRunner: TestTaskRunner

    @Inject
    private lateinit var autoResolutionTaskConfigWriter: TestAutoResolutionTaskConfigWriter

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var stringTranslator: StringTranslator

    private lateinit var fbfBenefitsRetailerUser: RetailerUserTester
    private lateinit var cartToken: Token<TokenType.CART>
    private lateinit var fbfBenefitsBrand1: BrandEvent
    private lateinit var fbfBenefitsBrand1RegularProduct: ProductEvent
    private lateinit var fbfBenefitsBrand1PreorderableProduct: ProductEvent
    private lateinit var fbfBenefitsBrand1RegularProductOption: ProductOptionEvent
    private lateinit var fbfBenefitsBrand1PreorderableProductOption: ProductOptionEvent
    private lateinit var fbfBenefitsBrand2: BrandEvent
    private lateinit var fbfBenefitsBrand2Product: ProductEvent
    private lateinit var fbfBenefitsBrand2ProductOption: ProductOptionEvent

    @BeforeEach
    fun setup() {
        settingsMutator.writeSingleValue(MOBILE_FS_CART_BRAND_LEVEL_INTERACTIONS_260722, false)
        fbfBenefitsRetailerUser = retailerUserTesterFactory.create()
        cartToken = fbfBenefitsRetailerUser.cartToken

        // Setup brand1 with one regular product and one preorderable product
        fbfBenefitsBrand1 = testSetupHelper.createBrand(
            profileImage = generateImage("https://brand1.jpg"),
            name = "Brand1",
            allowScheduledOrders = false,
            fulfilledByFaireStatus = FulfilledByFaireStatusType.ENROLLED_WITH_BENEFITS_US,
        )
        fbfBenefitsBrand1RegularProduct = testSetupHelper.publishProduct(brandToken = fbfBenefitsBrand1.token)
        fbfBenefitsBrand1RegularProductOption = testSetupHelper.createProductOption(
            productToken = fbfBenefitsBrand1RegularProduct.token,
            prices = listOf(
                ProductOption.Price(
                    geoConstraint = USA_GEOCONSTRAINT,
                    wholesalePrice = moneyOf(10_00L, USD),
                    retailPrice = moneyOf(20_00L, USD),
                ),
            ),
        )
        fbfBenefitsBrand1PreorderableProduct = testSetupHelper.publishProduct(
            brandToken = fbfBenefitsBrand1.token,
            preorderable = true,
            expectedShipDate = clock.currentDateTime().plusMonths(3),
        )
        fbfBenefitsBrand1PreorderableProductOption = testSetupHelper.createProductOption(
            productToken = fbfBenefitsBrand1PreorderableProduct.token,
            orderabilityType = ProductOption.OrderabilityType.PREORDER,
            expectedShipDate = clock.currentDateTime().plusMonths(3),
            prices = listOf(
                ProductOption.Price(
                    geoConstraint = USA_GEOCONSTRAINT,
                    wholesalePrice = moneyOf(15_25L, USD),
                    retailPrice = moneyOf(29_99L, USD),
                ),
            ),
        )

        // Setup brand2 that allows scheduled orders
        fbfBenefitsBrand2 = testSetupHelper.createBrand(
            profileImage = generateImage("https://brand2.jpg"),
            allowScheduledOrders = true,
            name = "Brand2",
            fulfilledByFaireStatus = FulfilledByFaireStatusType.ENROLLED_WITH_BENEFITS_US,
        )
        fbfBenefitsBrand2Product = testSetupHelper.publishProduct(brandToken = fbfBenefitsBrand2.token)
        fbfBenefitsBrand2ProductOption = testSetupHelper.createProductOption(
            productToken = fbfBenefitsBrand2Product.token,
            prices = listOf(
                ProductOption.Price(
                    geoConstraint = USA_GEOCONSTRAINT,
                    wholesalePrice = moneyOf(125_00L, USD),
                    retailPrice = moneyOf(249_99L, USD),
                ),
            ),
        )

        // Add non fbf benefits to cart to ensure they are excluded from results
        val nonFbfBenefitsBrand = testSetupHelper.createBrand(name = "Non-FBF Brand")
        val nonFbfBenefitsProduct = testSetupHelper.publishProduct(brandToken = nonFbfBenefitsBrand.token)
        val nonFbfBenefitsProductOption = testSetupHelper.createProductOption(
            productToken = nonFbfBenefitsProduct.token,
            prices = listOf(
                ProductOption.Price(
                    geoConstraint = USA_GEOCONSTRAINT,
                    wholesalePrice = moneyOf(5_25L, USD),
                    retailPrice = moneyOf(10_00L, USD),
                ),
            ),
        )
        fbfBenefitsRetailerUser.addToCart(nonFbfBenefitsProduct, nonFbfBenefitsProductOption)
    }

    @Test
    fun `endpoint returns empty response with minimum order amount when Faire Source cart is empty`() {
        val response = fbfBenefitsRetailerUser.getFaireSourceCart(cartToken)

        assertThat(response.insiderLabel?.text).isNull()
        assertThat(response.itemCount).isEqualTo(0)
        assertThat(response.minimumOrderAmount).isEqualToUSD(50_00L)
        assertThat(response.amountBelowMinimum).isEqualTo(response.minimumOrderAmount)
        assertThat(response.total).isEqualToUSD(0L)
        assertThat(response.brandTokenToBrandName).isEmpty()
        assertThat(response.collaborators).isEmpty()
        assertThat(response.itemGroups).isEmpty()
        assertThat(response.reviewInfo).isNull()
    }

    @Test
    fun `endpoint returns a single item group holding every active item ordered by most recently added`() {
        fbfBenefitsRetailerUser.addToCart(fbfBenefitsBrand1RegularProduct, fbfBenefitsBrand1RegularProductOption)
        clock.advance(1, TimeUnit.MINUTES)
        fbfBenefitsRetailerUser.addToCart(fbfBenefitsBrand2Product, fbfBenefitsBrand2ProductOption)
        clock.advance(1, TimeUnit.MINUTES)
        fbfBenefitsRetailerUser.addToCart(fbfBenefitsBrand1RegularProduct, fbfBenefitsBrand1PreorderableProductOption)

        val response = fbfBenefitsRetailerUser.getFaireSourceCart(cartToken)

        val activeCartItems = response.faireSourceBrandCarts.flatMap { it.cartItems.values }
        assertThat(activeCartItems).hasSize(3)
        assertThat(response.itemGroups.single().cartItemTokens).containsExactly(
            activeCartItems.cartItemToken(fbfBenefitsBrand1PreorderableProductOption),
            activeCartItems.cartItemToken(fbfBenefitsBrand2ProductOption),
            activeCartItems.cartItemToken(fbfBenefitsBrand1RegularProductOption),
        )
    }

    @Test
    fun `re-adding an item moves it to the front of the item group`() {
        fbfBenefitsRetailerUser.addToCart(fbfBenefitsBrand1RegularProduct, fbfBenefitsBrand1RegularProductOption)
        clock.advance(1, TimeUnit.MINUTES)
        fbfBenefitsRetailerUser.addToCart(fbfBenefitsBrand2Product, fbfBenefitsBrand2ProductOption)
        clock.advance(1, TimeUnit.MINUTES)
        fbfBenefitsRetailerUser.updateCart(
            UpdateCartRequestV2(
                items = listOf(
                    UpdateCartRequestV2.CartItemForUpdate(
                        productOptionToken = fbfBenefitsBrand1RegularProductOption.token.id,
                        quantity = 0L,
                    ),
                ),
            ),
        )
        clock.advance(1, TimeUnit.MINUTES)
        fbfBenefitsRetailerUser.addToCart(fbfBenefitsBrand1RegularProduct, fbfBenefitsBrand1RegularProductOption)

        val response = fbfBenefitsRetailerUser.getFaireSourceCart(cartToken)

        val activeCartItems = response.faireSourceBrandCarts.flatMap { it.cartItems.values }
        assertThat(response.itemGroups.single().cartItemTokens).containsExactly(
            activeCartItems.cartItemToken(fbfBenefitsBrand1RegularProductOption),
            activeCartItems.cartItemToken(fbfBenefitsBrand2ProductOption),
        )
    }

    @Test
    fun `no item group is returned when every item is saved for later`() {
        fbfBenefitsRetailerUser.updateCart(
            UpdateCartRequestV2(
                items = listOf(
                    UpdateCartRequestV2.CartItemForUpdate(
                        productOptionToken = fbfBenefitsBrand1RegularProductOption.token.id,
                        quantity = 1L,
                        savedForLater = true,
                    ),
                ),
            ),
        )

        val response = fbfBenefitsRetailerUser.getFaireSourceCart(cartToken)

        with(response) {
            assertThat(savedCartItems).hasSize(1)
            assertThat(faireSourceBrandCarts).hasSize(1)
            assertThat(itemGroups).isEmpty()
        }
    }

    @Test
    fun `item group excludes items from brand carts that are saved for later`() {
        fbfBenefitsRetailerUser.addToCart(fbfBenefitsBrand1RegularProduct, fbfBenefitsBrand1RegularProductOption)
        fbfBenefitsRetailerUser.addToCart(fbfBenefitsBrand2Product, fbfBenefitsBrand2ProductOption)
        fbfBenefitsRetailerUser.updateBrandCartSavedForLater(fbfBenefitsBrand2.token, savedForLater = true)

        val response = fbfBenefitsRetailerUser.getFaireSourceCart(cartToken)

        with(response) {
            assertThat(faireSourceBrandCarts).hasSize(2)
            val activeCartItems = faireSourceBrandCarts.flatMap { it.cartItems.values }
            assertThat(itemGroups.single().cartItemTokens).containsExactly(
                activeCartItems.cartItemToken(fbfBenefitsBrand1RegularProductOption),
            )
        }
    }

    @Test
    fun `item group holds every active item even when brands are selected`() {
        fbfBenefitsRetailerUser.addToCart(fbfBenefitsBrand1RegularProduct, fbfBenefitsBrand1RegularProductOption)
        clock.advance(1, TimeUnit.MINUTES)
        fbfBenefitsRetailerUser.addToCart(fbfBenefitsBrand2Product, fbfBenefitsBrand2ProductOption)

        val response = fbfBenefitsRetailerUser.getFaireSourceCart(
            cartToken = cartToken,
            selectedBrandTokens = listOf(fbfBenefitsBrand1.token),
        )

        assertThat(response.itemCount).isEqualTo(1)
        assertThat(response.faireSourceBrandCarts).hasSize(2)
        val activeCartItems = response.faireSourceBrandCarts.flatMap { it.cartItems.values }
        assertThat(response.itemGroups.single().cartItemTokens).containsExactly(
            activeCartItems.cartItemToken(fbfBenefitsBrand2ProductOption),
            activeCartItems.cartItemToken(fbfBenefitsBrand1RegularProductOption),
        )
    }

    @Test
    fun `endpoint returns faire source carts`() {
        fbfBenefitsRetailerUser.addToCart(fbfBenefitsBrand1RegularProduct, fbfBenefitsBrand1RegularProductOption)
        fbfBenefitsRetailerUser.addToCart(fbfBenefitsBrand2Product, fbfBenefitsBrand2ProductOption)

        val response = fbfBenefitsRetailerUser.getFaireSourceCart(cartToken)

        val faireSourceBrandCarts = response.faireSourceBrandCarts
        assertThat(faireSourceBrandCarts).hasSize(2)
        assertThat(faireSourceBrandCarts).allMatch { it.profileImage != null }

        assertThat(response.itemCount).isEqualTo(2)
        assertThat(response.reviewInfo).isNull()
    }

    @Test
    @RunJobs
    fun `returns per-brand collaboration info on faire source brand carts`() {
        val retailerSubUser = retailerUserTesterFactory.createSubUser(
            retailerToken = fbfBenefitsRetailerUser.retailerToken,
            cartToken = cartToken,
            firstName = "Sub",
            lastName = "User",
        )
        fbfBenefitsRetailerUser.addToCart(fbfBenefitsBrand1RegularProduct, fbfBenefitsBrand1RegularProductOption)
        retailerSubUser.addToCart(fbfBenefitsBrand2Product, fbfBenefitsBrand2ProductOption)

        val response = fbfBenefitsRetailerUser.getFaireSourceCart(cartToken)
        val faireSourceBrandCarts = response.faireSourceBrandCarts
        val brand1Cart = faireSourceBrandCarts.single { it.brandToken == fbfBenefitsBrand1.token.id }
        val brand2Cart = faireSourceBrandCarts.single { it.brandToken == fbfBenefitsBrand2.token.id }

        with(brand1Cart.collaborationInfo!!) {
            assertThat(totalCollaboratorCount).isEqualTo(1)
            assertThat(primaryCartCollaborator!!.fullName).isEqualTo("Test User")
            assertThat(primaryCartCollaborator!!.userToken).isEqualTo(fbfBenefitsRetailerUser.userToken.id)
        }
        assertThat(brand1Cart.collaborators.map { it.userToken }).containsExactly(fbfBenefitsRetailerUser.userToken.id)

        with(brand2Cart.collaborationInfo!!) {
            assertThat(totalCollaboratorCount).isEqualTo(1)
            assertThat(primaryCartCollaborator!!.fullName).isEqualTo("Sub User")
            assertThat(primaryCartCollaborator!!.userToken).isEqualTo(retailerSubUser.userToken.id)
        }
        assertThat(brand2Cart.collaborators.map { it.userToken }).containsExactly(retailerSubUser.userToken.id)

        assertThat(response.collaborators.map { it.userToken }).containsExactlyInAnyOrder(
            fbfBenefitsRetailerUser.userToken.id,
            retailerSubUser.userToken.id,
        )
    }

    @Test
    @RunJobs
    fun `returns unique collaborators across faire source brand carts`() {
        fbfBenefitsRetailerUser.addToCart(fbfBenefitsBrand1RegularProduct, fbfBenefitsBrand1RegularProductOption)
        fbfBenefitsRetailerUser.addToCart(fbfBenefitsBrand2Product, fbfBenefitsBrand2ProductOption)

        val response = fbfBenefitsRetailerUser.getFaireSourceCart(cartToken)
        val brand1Cart = response.faireSourceBrandCarts.single { it.brandToken == fbfBenefitsBrand1.token.id }
        val brand2Cart = response.faireSourceBrandCarts.single { it.brandToken == fbfBenefitsBrand2.token.id }

        assertThat(brand1Cart.collaborators.map { it.userToken }).containsExactly(fbfBenefitsRetailerUser.userToken.id)
        assertThat(brand2Cart.collaborators.map { it.userToken }).containsExactly(fbfBenefitsRetailerUser.userToken.id)

        val firstOccurrence = response.faireSourceBrandCarts
            .flatMap { it.collaborators }
            .first { it.userToken == fbfBenefitsRetailerUser.userToken.id }
        assertThat(response.collaborators).containsExactly(firstOccurrence)
    }

    @Test
    fun `endpoint returns correct Faire Source brand carts and totals`() {
        fbfBenefitsRetailerUser.addToCart(fbfBenefitsBrand1RegularProduct, fbfBenefitsBrand1RegularProductOption)
        fbfBenefitsRetailerUser.addToCart(fbfBenefitsBrand1RegularProduct, fbfBenefitsBrand1PreorderableProductOption)
        fbfBenefitsRetailerUser.addToCart(fbfBenefitsBrand2Product, fbfBenefitsBrand2ProductOption, quantity = 2)

        val response = fbfBenefitsRetailerUser.getFaireSourceCart(cartToken)
        assertThat(response.total).isEqualToUSD(275_25L)
        assertThat(response.minimumOrderAmount).isEqualToUSD(50_00L)
        assertThat(response.amountBelowMinimum).isEqualToUSD(-225_25L)
        assertThat(response.itemCount).isEqualTo(3)

        assertThat(response.faireSourceCheckoutTooltip).isNull()
        assertThat(response.disableCheckoutButton).isFalse()

        assertThat(response.brandTokenToBrandName).containsExactlyInAnyOrderEntriesOf(
            mapOf(
                fbfBenefitsBrand1.token.id to "Brand1",
                fbfBenefitsBrand2.token.id to "Brand2",
            ),
        )

        val faireSourceBrandCarts = response.faireSourceBrandCarts
        assertThat(faireSourceBrandCarts).hasSize(2)

        val faireSourceBrandCart1 = faireSourceBrandCarts.first { it.brandToken == fbfBenefitsBrand1.token.id }
        val faireSourceBrandCart2 = faireSourceBrandCarts.first { it.brandToken == fbfBenefitsBrand2.token.id }

        assertThat(faireSourceBrandCart1.brandName).isEqualTo("Brand1")
        assertThat(faireSourceBrandCart2.brandName).isEqualTo("Brand2")

        assertThat(faireSourceBrandCart1.allowScheduledOrders).isFalse()
        assertThat(faireSourceBrandCart2.allowScheduledOrders).isTrue()

        assertThat(faireSourceBrandCart1.cartItems).hasSize(2)
        assertThat(faireSourceBrandCart2.cartItems).hasSize(1)
        assertThat(faireSourceBrandCart1.total).isEqualToUSD(25_25L)
        assertThat(faireSourceBrandCart2.total).isEqualToUSD(250_00L)

        with(faireSourceBrandCart2.cartItems.values.first()) {
            assertThat(this.brandToken).isEqualTo(fbfBenefitsBrand2.token.id)
            assertThat(this.productToken).isEqualTo(fbfBenefitsBrand2Product.token.id)
            assertThat(this.productOptionToken).isEqualTo(fbfBenefitsBrand2ProductOption.token.id)
            assertThat(this.image).isNotNull()
            assertThat(this.price).isEqualToUSD(125_00L)
            assertThat(this.retailPrice).isEqualToUSD(249_99L)
            assertThat(this.quantity).isEqualTo(2)
            assertThat(this.totalPrice).isEqualToUSD(250_00L)
        }
    }

    @Test
    fun `endpoint returns correct Faire Source brand carts and totals when brands are selected`() {
        fbfBenefitsRetailerUser.addToCart(fbfBenefitsBrand1RegularProduct, fbfBenefitsBrand1RegularProductOption)
        fbfBenefitsRetailerUser.addToCart(fbfBenefitsBrand1RegularProduct, fbfBenefitsBrand1PreorderableProductOption)
        fbfBenefitsRetailerUser.addToCart(fbfBenefitsBrand2Product, fbfBenefitsBrand2ProductOption, quantity = 2)

        val response = fbfBenefitsRetailerUser.getFaireSourceCart(
            cartToken = cartToken,
            selectedBrandTokens = listOf(fbfBenefitsBrand1.token),
        )

        // These fields are calculated only for selected brands
        assertThat(response.total).isEqualToUSD(25_25L)
        assertThat(response.minimumOrderAmount).isEqualToUSD(50_00L)
        assertThat(response.amountBelowMinimum).isEqualToUSD(24_75L)
        assertThat(response.itemCount).isEqualTo(2)

        assertThat(response.disableCheckoutButton).isTrue()
        with(response.faireSourceCheckoutTooltip!!) {
            assertThat(message).isNotEmpty()
            // Verify the message is about the minimum order requirement
            assertThat(message).containsIgnoringCase("minimum")
            assertThat(ctaText).isNull()
            assertThat(ctaUrl).isNull()
        }

        val faireSourceBrandCarts = response.faireSourceBrandCarts
        assertThat(faireSourceBrandCarts).hasSize(2)

        val faireSourceBrandCart1 = faireSourceBrandCarts.first { it.brandToken == fbfBenefitsBrand1.token.id }
        val faireSourceBrandCart2 = faireSourceBrandCarts.first { it.brandToken == fbfBenefitsBrand2.token.id }

        assertThat(faireSourceBrandCart1.brandName).isEqualTo("Brand1")
        assertThat(faireSourceBrandCart2.brandName).isEqualTo("Brand2")

        assertThat(faireSourceBrandCart1.allowScheduledOrders).isFalse()
        assertThat(faireSourceBrandCart2.allowScheduledOrders).isTrue()

        assertThat(faireSourceBrandCart1.cartItems).hasSize(2)
        assertThat(faireSourceBrandCart2.cartItems).hasSize(1)
        assertThat(faireSourceBrandCart1.total).isEqualToUSD(25_25L)
        assertThat(faireSourceBrandCart2.total).isEqualToUSD(250_00L)

        with(faireSourceBrandCart2.cartItems.values.first()) {
            assertThat(this.brandToken).isEqualTo(fbfBenefitsBrand2.token.id)
            assertThat(this.productToken).isEqualTo(fbfBenefitsBrand2Product.token.id)
            assertThat(this.productOptionToken).isEqualTo(fbfBenefitsBrand2ProductOption.token.id)
            assertThat(this.image).isNotNull()
            assertThat(this.price).isEqualToUSD(125_00L)
            assertThat(this.retailPrice).isEqualToUSD(249_99L)
            assertThat(this.quantity).isEqualTo(2)
            assertThat(this.totalPrice).isEqualToUSD(250_00L)
        }
    }

    @Test
    fun `minimum is met until the Double Dash window ends`() {
        testSetupHelper.createMembership(retailerToken = fbfBenefitsRetailerUser.retailerToken)
        testSetupHelper.createBrandOrder(fbfBenefitsRetailerUser.retailerToken, fbfBenefitsBrand2.token, isFaireSource = true)

        val emptyCartResponse = fbfBenefitsRetailerUser.getFaireSourceCart(cartToken)

        assertThat(emptyCartResponse.amountBelowMinimum).isEqualToUSD(50_00L)

        fbfBenefitsRetailerUser.addToCart(fbfBenefitsBrand1RegularProduct, fbfBenefitsBrand1RegularProductOption)
        fbfBenefitsRetailerUser.addToCart(fbfBenefitsBrand2Product, fbfBenefitsBrand2ProductOption, quantity = 2)

        val belowMinimumResponse = fbfBenefitsRetailerUser.getFaireSourceCart(
            cartToken = cartToken,
            selectedBrandTokens = listOf(fbfBenefitsBrand1.token),
        )

        with(belowMinimumResponse) {
            assertThat(total).isEqualToUSD(10_00L)
            assertThat(minimumOrderAmount).isEqualToUSD(50_00L)
            assertThat(amountBelowMinimum).isEqualToUSD(0L)
        }

        val aboveMinimumResponse = fbfBenefitsRetailerUser.getFaireSourceCart(cartToken)

        assertThat(aboveMinimumResponse.amountBelowMinimum).isEqualToUSD(-210_00L)

        clock.advance(1, TimeUnit.DAYS)

        val afterWindowResponse = fbfBenefitsRetailerUser.getFaireSourceCart(
            cartToken = cartToken,
            selectedBrandTokens = listOf(fbfBenefitsBrand1.token),
        )

        assertThat(afterWindowResponse.amountBelowMinimum).isEqualToUSD(40_00L)
    }

    @Test
    fun `endpoint returns tooltip when brand is on vacation`() {
        val vacationBrand = testSetupHelper.createBrand(
            fulfilledByFaireStatus = FulfilledByFaireStatusType.ENROLLED_WITH_BENEFITS_US,
            vacationStartAt = clock.currentDateTime().minusDays(1),
            vacationEndAt = clock.currentDateTime().plusDays(7),
        )
        val vacationProduct = testSetupHelper.publishProduct(brandToken = vacationBrand.token)
        val vacationProductOption = testSetupHelper.createProductOption(
            productToken = vacationProduct.token,
            prices = listOf(
                ProductOption.Price(
                    geoConstraint = USA_GEOCONSTRAINT,
                    wholesalePrice = moneyOf(100_00L, USD),
                    retailPrice = moneyOf(200_00L, USD),
                ),
            ),
        )

        fbfBenefitsRetailerUser.addToCart(vacationProduct, vacationProductOption)

        val response = fbfBenefitsRetailerUser.getFaireSourceCart(cartToken)

        assertThat(response.disableCheckoutButton).isTrue()
        with(response.faireSourceCheckoutTooltip!!) {
            assertThat(message).isNotEmpty()
            assertThat(message).containsIgnoringCase("on pause")
            assertThat(message).contains(vacationBrand.name)
            assertThat(ctaText).isNull()
            assertThat(ctaUrl).isNull()
        }
    }

    @Test
    fun `endpoint returns no tooltip when cart is above minimum`() {
        fbfBenefitsRetailerUser.addToCart(fbfBenefitsBrand1RegularProduct, fbfBenefitsBrand1RegularProductOption)
        fbfBenefitsRetailerUser.addToCart(fbfBenefitsBrand2Product, fbfBenefitsBrand2ProductOption)

        val response = fbfBenefitsRetailerUser.getFaireSourceCart(cartToken)

        assertThat(response.total).isEqualToUSD(135_00L)
        assertThat(response.faireSourceCheckoutTooltip).isNull()
        assertThat(response.disableCheckoutButton).isFalse()
    }

    @Test
    fun `endpoint returns total and minimum in retailer currency for retailer with non-USD currency`() {
        val nonUsdFaireSourceRetailer = retailerUserTesterFactory.create(
            country = Country.CAN,
            currency = CurrencyUnit.CAD,
        )
        val nonUsdCartToken = nonUsdFaireSourceRetailer.cartToken

        nonUsdFaireSourceRetailer.addToCart(fbfBenefitsBrand1RegularProduct, fbfBenefitsBrand1RegularProductOption)
        nonUsdFaireSourceRetailer.addToCart(fbfBenefitsBrand1RegularProduct, fbfBenefitsBrand1PreorderableProductOption)
        nonUsdFaireSourceRetailer.addToCart(fbfBenefitsBrand2Product, fbfBenefitsBrand2ProductOption, quantity = 2)

        val response = nonUsdFaireSourceRetailer.getFaireSourceCart(nonUsdCartToken)
        assertThat(response.total).isEqualToCAD(357_82L)
        assertThat(response.minimumOrderAmount).isEqualToCAD(65_00L)
        assertThat(response.amountBelowMinimum).isEqualToCAD(-292_82L)
    }

    @Test
    fun `endpoint returns empty response with minimum in retailer currency for retailer with non-USD currency`() {
        val nonUsdFaireSourceRetailer = retailerUserTesterFactory.create(
            country = Country.CAN,
            currency = CurrencyUnit.CAD,
        )

        val response = nonUsdFaireSourceRetailer.getFaireSourceCart(nonUsdFaireSourceRetailer.cartToken)

        assertThat(response.total).isEqualToCAD(0L)
        assertThat(response.minimumOrderAmount).isEqualToCAD(65_00L)
        assertThat(response.amountBelowMinimum).isEqualTo(response.minimumOrderAmount)
    }

    @Test
    fun `endpoint returns correct shipment groups for regular, preordered, and scheduled orders`() {
        fbfBenefitsRetailerUser.addToCart(fbfBenefitsBrand1RegularProduct, fbfBenefitsBrand1RegularProductOption)
        fbfBenefitsRetailerUser.addToCart(fbfBenefitsBrand1PreorderableProduct, fbfBenefitsBrand1PreorderableProductOption)
        fbfBenefitsRetailerUser.addToCart(fbfBenefitsBrand2Product, fbfBenefitsBrand2ProductOption, quantity = 2)

        // Schedule the order for brand2
        val scheduledOrderDates = mapOf(
            fbfBenefitsBrand2.token.id to clock.currentDateTime().plusMonths(1).millis,
        )
        fbfBenefitsRetailerUser.updateCart(
            UpdateCartRequestV2(
                items = listOf(
                    UpdateCartRequestV2.CartItemForUpdate(
                        productOptionToken = fbfBenefitsBrand2ProductOption.token.id,
                        quantity = 2L,
                    ),
                ),
                requestedShipDates = scheduledOrderDates,
            ),
        )

        val response = fbfBenefitsRetailerUser.getFaireSourceCart(cartToken)

        val faireSourceShipmentGroup = response.faireSourceShipmentGroup
        assertThat(faireSourceShipmentGroup?.title).isEqualTo("Faire Source orders ship within 3 days.")
        assertThat(faireSourceShipmentGroup?.isFaireSourceLeadTime).isTrue()
        assertThat(faireSourceShipmentGroup?.isPreorder).isFalse()
        assertThat(faireSourceShipmentGroup?.cartItemTokens).isEmpty()
        assertThat(faireSourceShipmentGroup?.brandPromoString).isNull()

        val brandCarts = response.faireSourceBrandCarts
        assertThat(brandCarts).hasSize(2)

        val brandCart1 = brandCarts.first { it.brandToken == fbfBenefitsBrand1.token.id }
        val brandCart2 = brandCarts.first { it.brandToken == fbfBenefitsBrand2.token.id }

        assertThat(brandCart1.shipmentGroups).hasSize(2)
        assertThat(brandCart1.shipmentGroups[0].isFaireSourceLeadTime).isTrue()
        assertThat(brandCart1.shipmentGroups[0].isPreorder).isFalse()
        assertThat(brandCart1.shipmentGroups[0].title).isEqualTo("Faire Source orders ship within 3 days.")
        assertThat(brandCart1.shipmentGroups[1].isFaireSourceLeadTime).isFalse()
        assertThat(brandCart1.shipmentGroups[1].isPreorder).isTrue()
        assertThat(brandCart1.shipmentGroups[1].title).isEqualTo("Ships April 1, 2016")

        assertThat(brandCart2.shipmentGroups).hasSize(1)
        assertThat(brandCart2.shipmentGroups[0].isFaireSourceLeadTime).isFalse()
        assertThat(brandCart2.shipmentGroups[0].isPreorder).isFalse()
        assertThat(brandCart2.shipmentGroups[0].title).isEqualTo("Ships February 1, 2016")
    }

    @Test
    fun `endpoint returns faire source shipment group when all items are scheduled`() {
        fbfBenefitsRetailerUser.addToCart(fbfBenefitsBrand2Product, fbfBenefitsBrand2ProductOption, quantity = 2)
        val scheduledOrderDates = mapOf(
            fbfBenefitsBrand2.token.id to clock.currentDateTime().plusMonths(1).millis,
        )
        fbfBenefitsRetailerUser.updateCart(
            UpdateCartRequestV2(
                items = listOf(
                    UpdateCartRequestV2.CartItemForUpdate(
                        productOptionToken = fbfBenefitsBrand2ProductOption.token.id,
                        quantity = 2L,
                    ),
                ),
                requestedShipDates = scheduledOrderDates,
            ),
        )

        val response = fbfBenefitsRetailerUser.getFaireSourceCart(cartToken)

        val faireSourceShipmentGroup = response.faireSourceShipmentGroup
        assertThat(faireSourceShipmentGroup?.title).isEqualTo("Faire Source orders ship within 3 days.")
        assertThat(faireSourceShipmentGroup?.isFaireSourceLeadTime).isTrue()

        val brandCarts = response.faireSourceBrandCarts
        assertThat(brandCarts).hasSize(1)

        val brandCart = brandCarts.single()
        assertThat(brandCart.shipmentGroups).hasSize(1)
        assertThat(brandCart.shipmentGroups[0].isFaireSourceLeadTime).isFalse()
        assertThat(brandCart.shipmentGroups[0].isPreorder).isFalse()
        assertThat(brandCart.shipmentGroups[0].title).isEqualTo("Ships February 1, 2016")
    }

    @Test
    @RunJobs
    fun `endpoint returns removed cart items when products are auto-removed`() {
        autoResolutionTaskConfigWriter.createSyncConfig()

        fbfBenefitsRetailerUser.addToCart(fbfBenefitsBrand1RegularProduct, fbfBenefitsBrand1RegularProductOption)
        fbfBenefitsRetailerUser.addToCart(fbfBenefitsBrand1PreorderableProduct, fbfBenefitsBrand1PreorderableProductOption)
        fbfBenefitsRetailerUser.addToCart(fbfBenefitsBrand2Product, fbfBenefitsBrand2ProductOption)

        // Update products to make them unavailable
        testSetupHelper.updateProduct(fbfBenefitsBrand1RegularProduct.token) {
            it.copy(state = SALES_PAUSED, lifecycleState = UNPUBLISHED)
        }
        testSetupHelper.updateProduct(fbfBenefitsBrand2Product.token) {
            it.copy(state = SALES_PAUSED, lifecycleState = UNPUBLISHED)
        }
        // Run auto resolution which will move from cart items -> removed cart items
        taskRunner.runTask<AutoResolutionTask>()

        val response = fbfBenefitsRetailerUser.getFaireSourceCart(cartToken)

        assertThat(response.itemCount).isEqualTo(1)
        assertThat(response.removedCartItems).hasSize(2)
        val removedCartItemProductTokens = response.removedCartItems.map { it.productToken }
        assertThat(removedCartItemProductTokens).containsExactlyInAnyOrder(
            fbfBenefitsBrand1RegularProduct.token.id,
            fbfBenefitsBrand2Product.token.id,
        )

        val brandCart1 = response.faireSourceBrandCarts.first { it.brandToken == fbfBenefitsBrand1.token.id }
        val brandCart2 = response.faireSourceBrandCarts.first { it.brandToken == fbfBenefitsBrand2.token.id }

        assertThat(brandCart1.cartItems.values.map { it.productToken }).containsExactly(
            fbfBenefitsBrand1PreorderableProduct.token.id,
        )
        assertThat(brandCart2.cartItems).isEmpty()
    }

    @Test
    @RunJobs
    fun `side cart does not return removed cart items`() {
        autoResolutionTaskConfigWriter.createSyncConfig()

        fbfBenefitsRetailerUser.addToCart(fbfBenefitsBrand1RegularProduct, fbfBenefitsBrand1RegularProductOption)
        fbfBenefitsRetailerUser.addToCart(fbfBenefitsBrand1PreorderableProduct, fbfBenefitsBrand1PreorderableProductOption)
        fbfBenefitsRetailerUser.addToCart(fbfBenefitsBrand2Product, fbfBenefitsBrand2ProductOption)

        testSetupHelper.updateProduct(fbfBenefitsBrand1RegularProduct.token) {
            it.copy(state = SALES_PAUSED, lifecycleState = UNPUBLISHED)
        }
        testSetupHelper.updateProduct(fbfBenefitsBrand2Product.token) {
            it.copy(state = SALES_PAUSED, lifecycleState = UNPUBLISHED)
        }
        taskRunner.runTask<AutoResolutionTask>()

        val sideCartResponse = fbfBenefitsRetailerUser.getFaireSourceCart(cartToken, isSideCart = true)
        assertThat(sideCartResponse.itemCount).isEqualTo(1)
        assertThat(sideCartResponse.removedCartItems).isEmpty()
    }

    @Test
    fun `endpoint returns lead time and ship date fields when populated in BrandCartV2`() {
        val brandWithLeadTimes = testSetupHelper.createBrand(
            name = "Brand With Lead Times",
            leadTimeDays = 5L,
            lowerBoundLeadTimeDays = 3L,
            upperBoundLeadTimeDays = 7L,
            fulfilledByFaireStatus = FulfilledByFaireStatusType.ENROLLED_WITH_BENEFITS_US,
        )

        val product = testSetupHelper.publishProduct(brandToken = brandWithLeadTimes.token)
        val productOption = testSetupHelper.createProductOption(
            productToken = product.token,
            prices = listOf(
                ProductOption.Price(
                    geoConstraint = USA_GEOCONSTRAINT,
                    wholesalePrice = moneyOf(50_00L, USD),
                    retailPrice = moneyOf(100_00L, USD),
                ),
            ),
        )

        fbfBenefitsRetailerUser.addToCart(product, productOption)

        val requestedShipDate = clock.currentDateTime().plusDays(10).millis
        fbfBenefitsRetailerUser.updateCart(
            UpdateCartRequestV2(
                requestedShipDates = mapOf(brandWithLeadTimes.token.id to requestedShipDate),
            ),
        )

        val response = fbfBenefitsRetailerUser.getFaireSourceCart(cartToken)

        val brandCart = response.faireSourceBrandCarts.first { it.brandToken == brandWithLeadTimes.token.id }

        assertThat(brandCart.leadTimeDays).isEqualTo(5L)
        assertThat(brandCart.lowerBoundLeadTimeDays).isEqualTo(3L)
        assertThat(brandCart.upperBoundLeadTimeDays).isEqualTo(7L)
        assertThat(brandCart.requestedShipDate).isEqualTo(requestedShipDate)
    }

    @Test
    fun `when save for later Faire Source setting is disabled saved-for-later FBF brand carts are excluded`() {
        settingsMutator.writeSingleValue(ENABLE_SAVE_FOR_LATER_FAIRE_SOURCE_260203, false)

        fbfBenefitsRetailerUser.addToCart(fbfBenefitsBrand1RegularProduct, fbfBenefitsBrand1RegularProductOption)
        fbfBenefitsRetailerUser.addToCart(fbfBenefitsBrand2Product, fbfBenefitsBrand2ProductOption)
        fbfBenefitsRetailerUser.updateBrandCartSavedForLater(fbfBenefitsBrand2.token, savedForLater = true)

        with(fbfBenefitsRetailerUser.getFaireSourceCart(cartToken)) {
            assertThat(faireSourceBrandCarts).hasSize(1)
            assertThat(faireSourceBrandCarts.single().brandToken).isEqualTo(fbfBenefitsBrand1.token.id)
            assertThat(itemCount).isEqualTo(1)
        }
    }

    @Test
    fun `when save for later Faire Source setting is enabled saved-for-later FBF brand carts are included`() {
        fbfBenefitsRetailerUser.addToCart(fbfBenefitsBrand1RegularProduct, fbfBenefitsBrand1RegularProductOption)
        fbfBenefitsRetailerUser.addToCart(fbfBenefitsBrand2Product, fbfBenefitsBrand2ProductOption)
        fbfBenefitsRetailerUser.updateBrandCartSavedForLater(fbfBenefitsBrand2.token, savedForLater = true)

        with(fbfBenefitsRetailerUser.getFaireSourceCart(cartToken)) {
            assertThat(faireSourceBrandCarts).hasSize(2)
            assertThat(faireSourceBrandCarts.map { it.brandToken }).containsExactlyInAnyOrder(
                fbfBenefitsBrand1.token.id,
                fbfBenefitsBrand2.token.id,
            )
            assertThat(itemCount).isEqualTo(2)
        }
    }

    @Test
    fun `when ENABLE_SAVE_FOR_LATER_FAIRE_SOURCE_260203 setting is enabled saved-for-later flag is populated`() {
        fbfBenefitsRetailerUser.addToCart(fbfBenefitsBrand1RegularProduct, fbfBenefitsBrand1RegularProductOption)
        fbfBenefitsRetailerUser.updateBrandCartSavedForLater(fbfBenefitsBrand1.token, savedForLater = true)

        with(fbfBenefitsRetailerUser.getFaireSourceCart(cartToken)) {
            assertThat(faireSourceBrandCarts).hasSize(1)

            assertThat(faireSourceBrandCarts.map { it.brandToken }).containsExactlyInAnyOrder(
                fbfBenefitsBrand1.token.id,
            )
            assertThat(faireSourceBrandCarts.first().savedForLater).isTrue()
            assertThat(itemCount).isEqualTo(1)
        }
    }

    @Test
    fun `when ENABLE_SAVE_FOR_LATER_FAIRE_SOURCE_260203 is enabled saved-for-later carts are sorted by state then by last item added`() {
        val brand3 = testSetupHelper.createBrand(fulfilledByFaireStatus = FulfilledByFaireStatusType.ENROLLED_WITH_BENEFITS_US)
        val product3 = testSetupHelper.publishProduct(brandToken = brand3.token)
        val option3 = testSetupHelper.createProductOption(
            productToken = product3.token,
            prices = listOf(ProductOption.Price(USA_GEOCONSTRAINT, moneyOf(30_00L, USD), moneyOf(60_00L, USD))),
        )

        fbfBenefitsRetailerUser.addToCart(fbfBenefitsBrand1RegularProduct, fbfBenefitsBrand1RegularProductOption)
        clock.advance(1, TimeUnit.MINUTES)
        fbfBenefitsRetailerUser.addToCart(fbfBenefitsBrand2Product, fbfBenefitsBrand2ProductOption)
        clock.advance(1, TimeUnit.MINUTES)
        fbfBenefitsRetailerUser.addToCart(product3, option3)

        fbfBenefitsRetailerUser.updateBrandCartSavedForLater(fbfBenefitsBrand2.token, savedForLater = true)
        fbfBenefitsRetailerUser.updateBrandCartSavedForLater(brand3.token, savedForLater = true)

        assertThat(fbfBenefitsRetailerUser.getFaireSourceCart(cartToken).faireSourceBrandCarts.map { it.brandToken to it.savedForLater })
            .containsExactly(
                fbfBenefitsBrand1.token.id to false, // Active cart
                brand3.token.id to true, // Saved-for-later, most recent
                fbfBenefitsBrand2.token.id to true, // Saved-for-later, older
            )
    }

    @Test
    fun `endpoint returns saved cart items separately from active brand carts`() {
        fbfBenefitsRetailerUser.addToCart(fbfBenefitsBrand1RegularProduct, fbfBenefitsBrand1RegularProductOption)

        clock.advance(1, TimeUnit.MINUTES)
        fbfBenefitsRetailerUser.updateCart(
            UpdateCartRequestV2(
                items = listOf(
                    UpdateCartRequestV2.CartItemForUpdate(
                        productOptionToken = fbfBenefitsBrand1PreorderableProductOption.token.id,
                        quantity = 1L,
                        savedForLater = true,
                    ),
                ),
            ),
        )

        clock.advance(1, TimeUnit.MINUTES)
        fbfBenefitsRetailerUser.updateCart(
            UpdateCartRequestV2(
                items = listOf(
                    UpdateCartRequestV2.CartItemForUpdate(
                        productOptionToken = fbfBenefitsBrand2ProductOption.token.id,
                        quantity = 1L,
                        savedForLater = true,
                    ),
                ),
            ),
        )

        val response = fbfBenefitsRetailerUser.getFaireSourceCart(cartToken)

        assertThat(response.savedCartItems).hasSize(2)
        assertThat(response.savedCartItems.map { it.productToken }).containsExactly(
            fbfBenefitsBrand1PreorderableProduct.token.id,
            fbfBenefitsBrand2Product.token.id,
        )
        assertThat(response.savedCartItems).allMatch { it.savedForLater == true }
        assertThat(response.itemCount).isEqualTo(1)

        assertThat(response.brandTokenToBrandName).containsExactlyInAnyOrderEntriesOf(
            mapOf(
                fbfBenefitsBrand1.token.id to "Brand1",
                fbfBenefitsBrand2.token.id to "Brand2",
            ),
        )
    }

    @Test
    fun `endpoint populates selected per cart item`() {
        fbfBenefitsRetailerUser.addToCart(fbfBenefitsBrand1RegularProduct, fbfBenefitsBrand1RegularProductOption)
        fbfBenefitsRetailerUser.addToCart(fbfBenefitsBrand2Product, fbfBenefitsBrand2ProductOption)

        val brandCartsBeforeUnselecting = fbfBenefitsRetailerUser.getFaireSourceCart(cartToken).faireSourceBrandCarts
        assertThat(brandCartsBeforeUnselecting.flatMap { it.cartItems.values }.map { it.selected }).containsOnly(true)

        val brand2CartItemToken = brandCartsBeforeUnselecting
            .first { it.brandToken == fbfBenefitsBrand2.token.id }
            .cartItems.values.single()
            .token!!.toToken<TokenType.CART_ITEM>()
        fbfBenefitsRetailerUser.batchUpdateCartItemsSelected(
            BatchUpdateCartItemSelectedRequest(
                selectedByCartItemToken = mapOf(brand2CartItemToken.id to false),
            ),
        )

        val response = fbfBenefitsRetailerUser.getFaireSourceCart(cartToken)

        val brand1CartItems = response.faireSourceBrandCarts
            .first { it.brandToken == fbfBenefitsBrand1.token.id }
            .cartItems.values
        assertThat(brand1CartItems.map { it.selected }).containsOnly(true)

        with(
            response.faireSourceBrandCarts
                .first { it.brandToken == fbfBenefitsBrand2.token.id }
                .cartItems.values.single(),
        ) {
            assertThat(this.token).isEqualTo(brand2CartItemToken.id)
            assertThat(this.selected).isFalse()
        }

        assertThat(response.itemCount).isEqualTo(2)
    }

    @Test
    fun `endpoint returns Faire Source reviewInfo when an active review exists`() {
        val reviewer = retailerUserTesterFactory.createSubUser(
            retailerToken = fbfBenefitsRetailerUser.retailerToken,
            cartToken = cartToken,
            teamEnums = listOf(
                RetailerTeamConfiguration.RETAILER_USER.toTeamEnumProto(),
                RetailerTeamConfiguration.RETAILER_BUYER.toTeamEnumProto(),
            ),
        )
        fbfBenefitsRetailerUser.addToCart(fbfBenefitsBrand1RegularProduct, fbfBenefitsBrand1RegularProductOption)
        fbfBenefitsRetailerUser.createFaireSourceCartReview(
            request = CreateFaireSourceCartReviewRequest(
                reviewerAccountUserTokens = listOf(reviewer.accountUserToken.id),
            ),
        )

        val response = fbfBenefitsRetailerUser.getFaireSourceCart(cartToken)

        with(response) {
            assertThat(reviewInfo).isEqualTo(
                BrandCartV2.BrandCartReview(
                    status = BrandCartV2.ReviewStatus.NEEDS_REVIEW,
                    requestedBy = "Test",
                ),
            )
            assertThat(disableCheckoutButton).isTrue()
            assertThat(faireSourceCheckoutTooltip!!.message).isEqualTo(
                stringTranslator.get("cart.faire_source_brand_cart_preview.checkout_tooltip.below_minimum.message"),
            )
        }
    }

    @Test
    fun `endpoint does not return another retailers reviewInfo`() {
        val reviewer = retailerUserTesterFactory.createSubUser(
            retailerToken = fbfBenefitsRetailerUser.retailerToken,
            cartToken = cartToken,
            teamEnums = listOf(
                RetailerTeamConfiguration.RETAILER_USER.toTeamEnumProto(),
                RetailerTeamConfiguration.RETAILER_BUYER.toTeamEnumProto(),
            ),
        )
        fbfBenefitsRetailerUser.addToCart(fbfBenefitsBrand1RegularProduct, fbfBenefitsBrand1RegularProductOption)
        fbfBenefitsRetailerUser.createFaireSourceCartReview(
            request = CreateFaireSourceCartReviewRequest(
                reviewerAccountUserTokens = listOf(reviewer.accountUserToken.id),
            ),
        )

        val otherRetailerUser = retailerUserTesterFactory.create()
        otherRetailerUser.addToCart(fbfBenefitsBrand1RegularProduct, fbfBenefitsBrand1RegularProductOption)

        assertThat(otherRetailerUser.getFaireSourceCart(otherRetailerUser.cartToken).reviewInfo).isNull()
        assertThat(fbfBenefitsRetailerUser.getFaireSourceCart(cartToken).reviewInfo).isEqualTo(
            BrandCartV2.BrandCartReview(
                status = BrandCartV2.ReviewStatus.NEEDS_REVIEW,
                requestedBy = "Test",
            ),
        )
    }

    private fun List<CartItemV2>.cartItemToken(productOption: ProductOptionEvent): String {
        return single { it.productOptionToken == productOption.token.id }.token!!
    }

    private fun generateImage(imageName: String): Image {
        return Image(
            token = Token.generate<IMAGE>().id,
            url = imageName,
        )
    }
}
