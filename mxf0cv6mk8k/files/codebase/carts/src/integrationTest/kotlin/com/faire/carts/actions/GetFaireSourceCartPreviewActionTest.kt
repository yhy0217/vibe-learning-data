package com.faire.carts.actions

import com.faire.address.GeoConstraints.EU_GEOCONSTRAINT
import com.faire.api.isBadRequest
import com.faire.brands.BrandEvent
import com.faire.capabilities.RetailerTeamConfiguration
import com.faire.carts.CartSetting.ENABLE_CART_FILTER_IMPROVEMENTS_260202
import com.faire.carts.CartSetting.ENABLE_CART_PROMO_IMPROVEMENTS_260506
import com.faire.carts.CartSetting.SKIP_AUTO_RESOLUTION_ON_CART_FETCHES_XP_261211
import com.faire.carts.CoreCartSetting.ENABLE_ON_SALE_CART_PRIORITIZATION_261202
import com.faire.carts.CoreCartSetting.ENABLE_SAVE_FOR_LATER_FAIRE_SOURCE_260203
import com.faire.carts.MembershipTestUtils
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.filter_sections.CartFilters
import com.faire.carts.filter_sections.CartFilters.MINIMUM_REACHED_PREFIX
import com.faire.carts.filter_sections.CartFilters.MINIMUM_REACHED_VALUE
import com.faire.carts.filter_sections.CartFilters.SAVED_FOR_LATER_KEY_PREFIX
import com.faire.carts.filter_sections.CartFilters.SAVED_FOR_LATER_VALUE
import com.faire.carts.persistence.CartItemQueries
import com.faire.carts.proto.CreateFaireSourceCartReviewRequest
import com.faire.carts.retailers.RetailerUserTester
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.isEqualToUSD
import com.faire.core.money.moneyOf
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.products.inventory.InventoryQuantity
import com.faire.proto.carts.BrandCartV2
import com.faire.proto.data.ApplicableMembershipBenefits
import com.faire.proto.data.ApplicableMembershipBenefits.ApplicableMembershipBenefitType.INSIDER_FREE_SHIPPING
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.FulfilledByFaireStatusType
import com.faire.proto.data.Product.LifecycleState.UNPUBLISHED
import com.faire.proto.data.ProductOption
import com.faire.retailers.insider.MembershipEligibility
import com.faire.settings.FulfilledByFaireSetting
import com.faire.settings.Settings
import com.faire.settings.SettingsMutator
import com.faire.test.RunJobs
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.money.CurrencyUnit.EUR
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

@MiskTest(startService = true)
@TagProductArea(ProductArea.FAIRE_SOURCE)
internal class GetFaireSourceCartPreviewActionTest {
    @MiskTestModule
    private val module = TestCartsAppModule()

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var membershipTestUtils: MembershipTestUtils

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var settings: Settings

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var transactor: Transactor

    private lateinit var retailerUser: RetailerUserTester
    private lateinit var fbfMinimum: FaireMoney
    private lateinit var brand: BrandEvent
    private lateinit var otherBrand: BrandEvent

    @BeforeEach
    fun setup() {
        retailerUser = retailerUserTesterFactory.create()
        fbfMinimum = settings.get(FulfilledByFaireSetting.FULFILLED_BY_FAIRE_ORDER_MINIMUM_THRESHOLD)
        brand = testSetupHelper.createBrand(
            firstOrderMinimumAmountCents = 200_00L,
            fulfilledByFaireStatus = FulfilledByFaireStatusType.ENROLLED_WITH_BENEFITS_US,
        )
        otherBrand = testSetupHelper.createBrand(
            firstOrderMinimumAmountCents = 200_00L,
            fulfilledByFaireStatus = FulfilledByFaireStatusType.ENROLLED_WITH_BENEFITS_US,
        )
    }

    @Test
    fun `endpoint returns successfully`() {
        val response = retailerUser.getFaireSourceCartPreview()
        assertThat(response).isNotNull()
    }

    @Test
    fun `returns null if query does not match any faire source carts`() {
        val product = testSetupHelper.publishProduct(unitMultiplier = 10L, brandToken = brand.token, name = "Blue Candle")
        val productOption = testSetupHelper.createProductOption(productToken = product.token)

        retailerUser.addToCart(product, productOption, 30)

        val response = retailerUser.getFaireSourceCartPreview(query = "nomatch")

        assertThat(response.preview).isNull()
    }

    @Test
    fun `returns payload with all brands if any brand cart matches query`() {
        val product = testSetupHelper.publishProduct(unitMultiplier = 10L, brandToken = brand.token, name = "Blue Candle")
        val product2 = testSetupHelper.publishProduct(unitMultiplier = 10L, brandToken = otherBrand.token, name = "Blue Jacket")
        val productOption = testSetupHelper.createProductOption(productToken = product.token)
        val productOption2 = testSetupHelper.createProductOption(productToken = product2.token)

        membershipTestUtils.enrollInInsider(retailerUser.retailerToken, MembershipEligibility.NAM_V4_LOW)
        val sharedBenefits = ApplicableMembershipBenefits(benefits = listOf(INSIDER_FREE_SHIPPING))
        testSetupHelper.addInsiderBenefitsForRetailer(
            retailerToken = retailerUser.retailerToken,
            brandToken = brand.token,
            applicableBenefits = sharedBenefits,
        )
        testSetupHelper.addInsiderBenefitsForRetailer(
            retailerToken = retailerUser.retailerToken,
            brandToken = otherBrand.token,
            applicableBenefits = sharedBenefits,
        )
        retailerUser.addToCart(product, productOption, 30)
        retailerUser.addToCart(product2, productOption2, 20)

        // only the first brand matches, but the response should contain both brands because they're both part of the FS cart.
        val response = retailerUser.getFaireSourceCartPreview(query = "candle")

        assertThat(response.preview).isNotNull()
        with(response.preview!!) {
            assertThat(brands).hasSize(2)
            assertThat(brands.map { it.token }).containsExactlyInAnyOrder(brand.token.id, otherBrand.token.id)
            assertThat(brands.single { it.token == brand.token.id }.profileImage).isEqualTo(brand.profileImage)
            assertThat(brands.single { it.token == otherBrand.token.id }.profileImage).isEqualTo(otherBrand.profileImage)
            assertThat(total).isEqualToUSD(500_00L)
            assertThat(amountBelowMinimum).isEqualToUSD(0L)
            assertThat(minimumOrderAmount).isEqualTo(fbfMinimum)
            assertThat(insiderLabel?.text).isEqualTo("Free shipping unlocked")
        }
    }

    @Test
    fun `totalAfterDiscount reflects product-level brand promo discount`() {
        val product = testSetupHelper.publishProduct(unitMultiplier = 10L, brandToken = brand.token, name = "Blue Candle")
        val productOption = testSetupHelper.createProductOption(productToken = product.token)
        testSetupHelper.createProductBrandPromo(productToken = product.token, brandToken = brand.token, discountBps = 50_00L)

        retailerUser.addToCart(product, productOption, 30)

        val response = retailerUser.getFaireSourceCartPreview(query = "candle")

        assertThat(response.preview).isNotNull()
        with(response.preview!!) {
            assertThat(totalBeforeDiscount).isEqualToUSD(300_00L)
            assertThat(totalAfterDiscount).isEqualToUSD(150_00L)
            assertThat(total).isEqualTo(totalAfterDiscount)
        }
    }

    @Test
    fun `totalAfterDiscount reflects earned cart-tier brand promo discount`() {
        settingsMutator.writeSingleValue(ENABLE_CART_PROMO_IMPROVEMENTS_260506, true)

        val product = testSetupHelper.publishProduct(unitMultiplier = 10L, brandToken = brand.token, name = "Blue Candle")
        val productOption = testSetupHelper.createProductOption(productToken = product.token)
        // Earned cart-tier promo: 20% off once the brand cart total reaches $100.
        testSetupHelper.createBrandPromoCollection(
            brandToken = brand.token,
            childPromos = listOf(
                testSetupHelper.createBrandPromo(
                    minimumAmount = moneyOf(100_00L, "USD"),
                    discountBps = 20_00L,
                ),
            ),
        )

        retailerUser.addToCart(product, productOption, 30) // $300, earns the 20% off tier

        val response = retailerUser.getFaireSourceCartPreview(query = "candle")

        assertThat(response.preview).isNotNull()
        with(response.preview!!) {
            assertThat(totalBeforeDiscount).isEqualToUSD(300_00L)
            assertThat(totalAfterDiscount).isEqualToUSD(240_00L)
            // Deprecated `total` keeps its legacy meaning (item subtotal, ignoring earned brand promos).
            assertThat(total).isEqualToUSD(300_00L)
        }
    }

    @Test
    @RunJobs
    fun `returns amount below minimum before and after items go out of stock`() {
        membershipTestUtils.enrollInInsider(retailerUser.retailerToken, MembershipEligibility.NAM_V4_LOW)
        val product = testSetupHelper.publishProduct(unitMultiplier = 2L, brandToken = brand.token, name = "Blue Candle")
        val product2 = testSetupHelper.publishProduct(unitMultiplier = 2L, brandToken = otherBrand.token, name = "Blue Jacket")
        val productOption = testSetupHelper.createProductOption(productToken = product.token, availableUnits = 10L)
        val productOption2 = testSetupHelper.createProductOption(productToken = product2.token, availableUnits = 10L)

        retailerUser.addToCart(product, productOption, 2)
        retailerUser.addToCart(product2, productOption2, 2)

        // only the first brand matches, but the response should contain both brands because they're both part of the FS cart.
        val response = retailerUser.getFaireSourceCartPreview(query = "candle")

        assertThat(response.preview).isNotNull()
        with(response.preview!!) {
            assertThat(brands).hasSize(2)
            assertThat(total).isEqualToUSD(40_00L)
            assertThat(minimumOrderAmount).isEqualTo(fbfMinimum)
            assertThat(amountBelowMinimum).isEqualToUSD(10_00L)
            assertThat(reviewInfo).isNull()
        }

        testSetupHelper.setProductOptionAvailableQuantity(productOption, InventoryQuantity.Quantity(0L))
        testSetupHelper.setProductOptionAvailableQuantity(productOption2, InventoryQuantity.Quantity(0L))

        val outOfStockPreview = retailerUser.getFaireSourceCartPreview().preview!!
        with(outOfStockPreview) {
            assertThat(total).isEqualToUSD(0L)
            assertThat(minimumOrderAmount).isEqualTo(fbfMinimum)
            assertThat(amountBelowMinimum).isEqualTo(fbfMinimum)
        }
        assertThat(getPositiveQuantityCartItemCount()).isEqualTo(2)
    }

    @Test
    fun `preview returns Faire Source reviewInfo when an active review exists`() {
        val reviewer = retailerUserTesterFactory.createSubUser(
            retailerToken = retailerUser.retailerToken,
            cartToken = retailerUser.cartToken,
            teamEnums = listOf(
                RetailerTeamConfiguration.RETAILER_USER.toTeamEnumProto(),
                RetailerTeamConfiguration.RETAILER_BUYER.toTeamEnumProto(),
            ),
        )
        val product = testSetupHelper.publishProduct(unitMultiplier = 10L, brandToken = brand.token, name = "Blue Candle")
        val productOption = testSetupHelper.createProductOption(productToken = product.token)
        retailerUser.addToCart(product, productOption, 30)
        retailerUser.createFaireSourceCartReview(
            request = CreateFaireSourceCartReviewRequest(
                reviewerAccountUserTokens = listOf(reviewer.accountUserToken.id),
            ),
        )

        val response = retailerUser.getFaireSourceCartPreview()

        with(response.preview!!) {
            assertThat(reviewInfo).isEqualTo(
                BrandCartV2.BrandCartReview(
                    status = BrandCartV2.ReviewStatus.NEEDS_REVIEW,
                    requestedBy = "Test",
                ),
            )
            assertThat(disableCheckoutButton).isFalse()
            assertThat(faireSourceCheckoutTooltip).isNull()
        }
    }

    @Test
    fun `calculates total across brands with different currencies`() {
        val eurBrand = testSetupHelper.createBrand(
            firstOrderMinimumAmountCents = 200_00L,
            shopCurrency = EUR,
            fulfilledByFaireStatus = FulfilledByFaireStatusType.ENROLLED_WITH_BENEFITS_US,
        )
        val product = testSetupHelper.publishProduct(unitMultiplier = 2L, brandToken = brand.token, name = "Blue Candle")
        val product2 = testSetupHelper.publishProduct(unitMultiplier = 2L, brandToken = eurBrand.token, name = "Blue Jacket")
        val productOption = testSetupHelper.createProductOption(productToken = product.token)
        val productOption2 = testSetupHelper.createProductOption(
            productToken = product2.token,
            prices = listOf(
                ProductOption.Price(
                    geoConstraint = EU_GEOCONSTRAINT,
                    wholesalePrice = moneyOf(10_00L, EUR),
                    retailPrice = moneyOf(20_00L, EUR),
                ),
            ),
        )

        retailerUser.addToCart(product, productOption, 2)
        retailerUser.addToCart(product2, productOption2, 2)
        // only the first brand matches, but the response should contain both brands because they're both part of the FS cart.
        val response = retailerUser.getFaireSourceCartPreview(query = "candle")

        assertThat(response.preview).isNotNull()
        with(response.preview!!) {
            assertThat(brands).hasSize(2)
            // multiplier for EUR-> USD is 1.25 in tests, so this is:
            // 2*10_00 USD + 2*10_00 EUR * 1.25 = 45_00 USD
            assertThat(total).isEqualToUSD(45_00L)
            assertThat(minimumOrderAmount).isEqualTo(fbfMinimum)
            assertThat(amountBelowMinimum).isEqualToUSD(5_00L)
        }
    }

    @Test
    fun `when ENABLE_SAVE_FOR_LATER_FAIRE_SOURCE_260203 is disabled saved-for-later carts are excluded from preview`() {
        settingsMutator.writeSingleValue(ENABLE_SAVE_FOR_LATER_FAIRE_SOURCE_260203, false)

        val product = testSetupHelper.publishProduct(unitMultiplier = 2L, brandToken = brand.token, name = "Active Product")
        val productOption = testSetupHelper.createProductOption(productToken = product.token)
        val product2 = testSetupHelper.publishProduct(unitMultiplier = 2L, brandToken = otherBrand.token, name = "Saved Product")
        val productOption2 = testSetupHelper.createProductOption(productToken = product2.token)

        retailerUser.addToCart(product, productOption, 2)
        retailerUser.addToCart(product2, productOption2, 2)
        retailerUser.updateBrandCartSavedForLater(otherBrand.token, savedForLater = true)

        val response = retailerUser.getFaireSourceCartPreview()

        assertThat(response.preview).isNotNull()
        with(response.preview!!) {
            assertThat(brands).hasSize(1)
            assertThat(brands.single().token).isEqualTo(brand.token.id)
            assertThat(total).isEqualToUSD(20_00L)
            assertThat(itemCount).isEqualTo(1)
        }
    }

    @Test
    fun `when ENABLE_SAVE_FOR_LATER_FAIRE_SOURCE_260203 is enabled saved-for-later carts are included in preview`() {
        val product = testSetupHelper.publishProduct(unitMultiplier = 2L, brandToken = brand.token, name = "Active Product")
        val productOption = testSetupHelper.createProductOption(productToken = product.token)
        val product2 = testSetupHelper.publishProduct(unitMultiplier = 2L, brandToken = otherBrand.token, name = "Saved Product")
        val productOption2 = testSetupHelper.createProductOption(productToken = product2.token)

        retailerUser.addToCart(product, productOption, 2)
        retailerUser.addToCart(product2, productOption2, 2)
        retailerUser.updateBrandCartSavedForLater(otherBrand.token, savedForLater = true)

        val response = retailerUser.getFaireSourceCartPreview()

        assertThat(response.preview).isNotNull()
        with(response.preview!!) {
            assertThat(brands).hasSize(2)
            assertThat(brands.map { it.token }).containsExactlyInAnyOrder(
                brand.token.id,
                otherBrand.token.id,
            )
            assertThat(total).isEqualToUSD(40_00L)
            assertThat(itemCount).isEqualTo(2)
        }
    }

    @Test
    @RunJobs
    fun `new cart filters are ignored when ENABLE_CART_FILTER_IMPROVEMENTS_260202 is disabled`() {
        settingsMutator.writeSingleValue(ENABLE_CART_FILTER_IMPROVEMENTS_260202, false)

        val product = testSetupHelper.publishProduct(unitMultiplier = 2L, brandToken = brand.token)
        val productOption = testSetupHelper.createProductOption(productToken = product.token)
        retailerUser.addToCart(product, productOption, 2) // below minimum

        assertThat(
            retailerUser.getFaireSourceCartPreview(
                filterBrandCartsByKeys = listOf(CartFilters.buildOptionKey(MINIMUM_REACHED_PREFIX, MINIMUM_REACHED_VALUE)),
            ).preview,
        ).isNotNull()
    }

    @Test
    @RunJobs
    fun `on sale filter is applied when ENABLE_ON_SALE_CART_PRIORITIZATION_261202 is enabled and 260202 is disabled`() {
        settingsMutator.writeSingleValue(ENABLE_CART_FILTER_IMPROVEMENTS_260202, false)
        settingsMutator.writeSingleValue(ENABLE_ON_SALE_CART_PRIORITIZATION_261202, true)

        val product = testSetupHelper.publishProduct(unitMultiplier = 2L, brandToken = brand.token)
        val productOption = testSetupHelper.createProductOption(productToken = product.token)
        retailerUser.addToCart(product, productOption, 2) // below minimum

        assertThat(
            retailerUser.getFaireSourceCartPreview(
                filterBrandCartsByKeys = listOf(
                    CartFilters.buildOptionKey(CartFilters.SALE_PREFIX, CartFilters.ON_SALE_VALUE),
                ),
            ).preview,
        ).isNull()
        assertThat(
            retailerUser.getFaireSourceCartPreview(
                filterBrandCartsByKeys = listOf(
                    CartFilters.buildOptionKey(MINIMUM_REACHED_PREFIX, MINIMUM_REACHED_VALUE),
                ),
            ).preview,
        ).isNotNull()
    }

    @Test
    @RunJobs
    fun `on sale filter is ignored when both 261202 and 260202 are disabled`() {
        settingsMutator.writeSingleValue(ENABLE_CART_FILTER_IMPROVEMENTS_260202, false)
        settingsMutator.writeSingleValue(ENABLE_ON_SALE_CART_PRIORITIZATION_261202, false)

        val product = testSetupHelper.publishProduct(unitMultiplier = 2L, brandToken = brand.token)
        val productOption = testSetupHelper.createProductOption(productToken = product.token)
        retailerUser.addToCart(product, productOption, 2)

        assertThat(
            retailerUser.getFaireSourceCartPreview(
                filterBrandCartsByKeys = listOf(
                    CartFilters.buildOptionKey(CartFilters.SALE_PREFIX, CartFilters.ON_SALE_VALUE),
                ),
            ).preview,
        ).isNotNull()
    }

    @Test
    @RunJobs
    fun `saved for later filter is applied when ENABLE_CART_FILTER_IMPROVEMENTS_260202 is disabled`() {
        settingsMutator.writeSingleValue(ENABLE_CART_FILTER_IMPROVEMENTS_260202, false)

        val product = testSetupHelper.publishProduct(unitMultiplier = 2L, brandToken = brand.token)
        val productOption = testSetupHelper.createProductOption(productToken = product.token)
        retailerUser.addToCart(product, productOption, 2)
        val savedForLaterFilter = listOf(CartFilters.buildOptionKey(SAVED_FOR_LATER_KEY_PREFIX, SAVED_FOR_LATER_VALUE))

        assertThat(retailerUser.getFaireSourceCartPreview(filterBrandCartsByKeys = savedForLaterFilter).preview).isNull()

        retailerUser.updateBrandCartSavedForLater(brand.token, savedForLater = true)

        assertThat(retailerUser.getFaireSourceCartPreview(filterBrandCartsByKeys = savedForLaterFilter).preview).isNotNull()
    }

    @Test
    fun `malformed filter keys are rejected as a bad request`() {
        assertThatThrownBy {
            retailerUser.getFaireSourceCartPreview(
                filterBrandCartsByKeys = listOf(SAVED_FOR_LATER_KEY_PREFIX, MINIMUM_REACHED_PREFIX),
            )
        }.isBadRequest("filter keys contain invalid key(s): [saved_for_later, minimum_reached]")
    }

    @Test
    @RunJobs
    fun `returns preview only when filters are satisfied`() {
        val product = testSetupHelper.publishProduct(unitMultiplier = 2L, brandToken = brand.token)
        val productOption = testSetupHelper.createProductOption(productToken = product.token)
        retailerUser.addToCart(product, productOption, 2) // $20, below minimum

        assertThat(
            retailerUser.getFaireSourceCartPreview(
                filterBrandCartsByKeys = listOf(CartFilters.buildOptionKey(MINIMUM_REACHED_PREFIX, MINIMUM_REACHED_VALUE)),
            ).preview,
        ).isNull()

        retailerUser.addToCart(product, productOption, 6) // $60, above Faire Source minimum

        assertThat(
            retailerUser.getFaireSourceCartPreview(
                filterBrandCartsByKeys = listOf(CartFilters.buildOptionKey(MINIMUM_REACHED_PREFIX, MINIMUM_REACHED_VALUE)),
            ).preview,
        ).isNotNull()
    }

    @Test
    @RunJobs
    fun `minimum reached filter returns preview when any fbf brand cart reaches minimum`() {
        val product = testSetupHelper.publishProduct(unitMultiplier = 10L, brandToken = brand.token)
        val productOption = testSetupHelper.createProductOption(productToken = product.token)
        retailerUser.addToCart(product, productOption, 30)

        assertThat(
            retailerUser.getFaireSourceCartPreview(
                filterBrandCartsByKeys = listOf(CartFilters.buildOptionKey(MINIMUM_REACHED_PREFIX, MINIMUM_REACHED_VALUE)),
            ).preview,
        ).isNotNull()
    }

    @Test
    fun `when ENABLE_SAVE_FOR_LATER_FAIRE_SOURCE_260203 is enabled preview brands are sorted by state then by last item added`() {
        val brand3 = testSetupHelper.createBrand(
            firstOrderMinimumAmountCents = 200_00L,
            fulfilledByFaireStatus = FulfilledByFaireStatusType.ENROLLED_WITH_BENEFITS_US,
        )

        val product1 = testSetupHelper.publishProduct(unitMultiplier = 10L, brandToken = brand.token)
        val productOption1 = testSetupHelper.createProductOption(productToken = product1.token)
        val product2 = testSetupHelper.publishProduct(unitMultiplier = 10L, brandToken = otherBrand.token)
        val productOption2 = testSetupHelper.createProductOption(productToken = product2.token)
        val product3 = testSetupHelper.publishProduct(unitMultiplier = 10L, brandToken = brand3.token)
        val productOption3 = testSetupHelper.createProductOption(productToken = product3.token)

        // Add items with increasing timestamps
        retailerUser.addToCart(product1, productOption1, 30)
        clock.advance(1, TimeUnit.MINUTES)
        retailerUser.addToCart(product2, productOption2, 30)
        clock.advance(1, TimeUnit.MINUTES)
        retailerUser.addToCart(product3, productOption3, 30)

        // Save brand2 and brand3 for later
        retailerUser.updateBrandCartSavedForLater(brand3.token, savedForLater = true)

        val response = retailerUser.getFaireSourceCartPreview()

        assertThat(response.preview).isNotNull()
        // Brands sorted by ACTIVE first, then SAVED_FOR_LATER, within each group by lastItemAddedAt DESC
        val previewBrandTokens = response.preview!!.brands.map { it.token }
        assertThat(previewBrandTokens).containsExactly(
            otherBrand.token.id, // Active, added second
            brand.token.id, // Active, added first
            brand3.token.id, // Saved-for-later, most recently added
        )

        // Verify the full cart brand ordering and product images matches the preview
        val fullCartResponse = retailerUser.getFaireSourceCart(retailerUser.cartToken)
        val fullCartBrandTokens = fullCartResponse.faireSourceBrandCarts.map { it.brandToken }
        assertThat(previewBrandTokens).containsExactlyElementsOf(fullCartBrandTokens)

        val fullCartImageTokens: List<String> = fullCartResponse.faireSourceBrandCarts.map { brandCart ->
            brandCart.cartItems.values.single().image!!.token!!
        }
        val previewImageTokens: List<String> = response.preview!!.cartItemImages.map { it.token!! }
        assertThat(previewImageTokens).containsExactlyElementsOf(fullCartImageTokens)
    }

    @Test
    @RunJobs
    fun `preview reflects entire Faire source cart even if filter applies to subset`() {
        val product = testSetupHelper.publishProduct(unitMultiplier = 10L, brandToken = brand.token)
        val product2 = testSetupHelper.publishProduct(unitMultiplier = 2L, brandToken = otherBrand.token)
        val productOption = testSetupHelper.createProductOption(productToken = product.token)
        val productOption2 = testSetupHelper.createProductOption(productToken = product2.token)

        retailerUser.addToCart(product, productOption, 30) // above minimum
        retailerUser.addToCart(product2, productOption2, 2) // below minimum

        with(retailerUser.getFaireSourceCartPreview()) {
            assertThat(preview!!.brands).hasSize(2)
            assertThat(preview!!.total).isEqualToUSD(320_00L)
        }

        with(
            retailerUser.getFaireSourceCartPreview(
                filterBrandCartsByKeys = listOf(CartFilters.buildOptionKey(MINIMUM_REACHED_PREFIX, MINIMUM_REACHED_VALUE)),
            ),
        ) {
            assertThat(preview!!.brands).hasSize(2)
            assertThat(preview!!.total).isEqualToUSD(320_00L)
        }
    }

    @Test
    @RunJobs
    fun `preview does not auto-resolve cart item issues but the Faire Source cart does`() {
        settingsMutator.writeSingleValue(SKIP_AUTO_RESOLUTION_ON_CART_FETCHES_XP_261211, false)
        val product = testSetupHelper.publishProduct(unitMultiplier = 10L, brandToken = brand.token)
        val productOption = testSetupHelper.createProductOption(productToken = product.token)
        retailerUser.addToCart(product, productOption, 30)
        testSetupHelper.updateProduct(product.token) { event -> event.copy(lifecycleState = UNPUBLISHED) }

        retailerUser.getFaireSourceCartPreview()
        assertThat(getPositiveQuantityCartItemCount()).isEqualTo(1)

        retailerUser.getFaireSourceCart(retailerUser.cartToken)
        assertThat(getPositiveQuantityCartItemCount()).isEqualTo(0)
    }

    private fun getPositiveQuantityCartItemCount(): Int {
        return transactor.callPrimaryReadOnly { session ->
            CartItemQueries.getAllCartItemsForCart(session, retailerUser.cartToken).size
        }
    }
}
