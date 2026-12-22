package com.faire.carts.actions

import com.faire.address.GeoConstraints.USA_GEOCONSTRAINT
import com.faire.address.LegacyStateOrProvince
import com.faire.brands.BrandEvent
import com.faire.carts.FakeInternalCartSummaryServiceApi
import com.faire.carts.PrePackTestUtils
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.getAllCartItems
import com.faire.carts.issues.auto_resolution.AutoResolutionEngine
import com.faire.carts.retailers.RetailerUserTester
import com.faire.carts.test.PriceBuilder
import com.faire.carts.test.ProductBuilder
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.localization.LocaleKey
import com.faire.localization.StringTranslator
import com.faire.proto.carts.BrandCartPreview.Tooltip
import com.faire.proto.carts.BrandCartV2
import com.faire.proto.carts.BrandCartV2.State.BLOCKED_EXCLUSIVITY
import com.faire.proto.carts.BrandCartV2.State.PLATFORM_RESTRICTED
import com.faire.proto.carts.BrandCartV2.State.PLATFORM_RESTRICTED_BUSINESS_USE_BUYERS
import com.faire.proto.carts.BrandCartV2.State.REGION_RESTRICTED
import com.faire.proto.carts.InternalCartSummaryResponse
import com.faire.proto.data.Disclaimer
import com.faire.test.RunJobs
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.ObjectAssert
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class CartBrandRestrictionsTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var internalCartSummaryServiceApi: FakeInternalCartSummaryServiceApi

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    @Inject
    private lateinit var prePackTestUtils: PrePackTestUtils

    @Inject
    private lateinit var autoResolutionEngine: AutoResolutionEngine

    @Inject
    private lateinit var stringTranslator: StringTranslator

    private lateinit var retailer: RetailerUserTester
    private lateinit var brand: BrandEvent
    private lateinit var productTokens: List<Token<PRODUCT>>

    @BeforeEach
    fun setup() {
        retailer = retailerUserTesterFactory.create()
        brand = testSetupHelper.createBrand()

        val products = List(2) { productBuilderProvider.get().build(brand) }
        productTokens = products.map { it.token }

        val cartItems = retailer.addToCart(*products.toTypedArray(), cases = 20L).getAllCartItems()

        internalCartSummaryServiceApi.setResponse(cartItems) {
            InternalCartSummaryResponse(brandTokensReadyToCheckout = listOf(brand.token.id))
        }
    }

    @Test
    @RunJobs
    fun `brand stops selling to the retailer's region`() {
        assertBrandCartHasNoDisclaimer()

        testSetupHelper.updateBrand(brand.token) { it.copy(forbiddenStates = listOf(LegacyStateOrProvince.CA.name)) }

        assertBrandCartHasDisclaimer("This brand does not sell in your region.", REGION_RESTRICTED)
    }

    @Test
    @RunJobs
    fun `brand stops selling on the retailer's platform - online only`() {
        testSetupHelper.updateRetailer(retailer.retailerToken) { it.copy(isOnlineOnly = true) }
        assertBrandCartHasNoDisclaimer()

        testSetupHelper.updateBrand(brand.token) { it.copy(forbidsOnlineOnlyRetailers = true) }

        assertBrandCartHasDisclaimer("This brand is not available to social sellers.", PLATFORM_RESTRICTED)
    }

    @Test
    @RunJobs
    fun `brand stops selling on the retailer's platform - social seller`() {
        testSetupHelper.updateRetailer(retailer.retailerToken) { it.copy(isSocialSeller = true) }
        assertBrandCartHasNoDisclaimer()

        testSetupHelper.updateBrand(brand.token) { it.copy(forbidsSocialMediaOnlyRetailers = true) }

        assertBrandCartHasDisclaimer("This brand is not available to social sellers.", PLATFORM_RESTRICTED)
    }

    @Test
    @RunJobs
    fun `brand stops selling on the retailer's platform - business-use buyer`() {
        testSetupHelper.updateRetailer(retailer.retailerToken) { it.copy(isReseller = false) }
        assertBrandCartHasNoDisclaimer()

        testSetupHelper.updateBrand(brand.token) { it.copy(forbidsBusinessUseBuyers = true) }

        assertBrandCartHasDisclaimer("This brand is only available when buying for resale.", PLATFORM_RESTRICTED_BUSINESS_USE_BUYERS)
    }

    @Test
    @RunJobs
    fun `business-use buyer restriction is not applied when isReseller is null (fail-open)`() {
        assertBrandCartHasNoDisclaimer()

        testSetupHelper.updateBrand(brand.token) { it.copy(forbidsBusinessUseBuyers = true) }

        assertBrandCartHasNoDisclaimer()
    }

    @Test
    @RunJobs
    fun `business-use buyer restriction disclaimer is localized`() {
        retailer.setLocale(LocaleKey.FRENCH)
        testSetupHelper.updateRetailer(retailer.retailerToken) { it.copy(isReseller = false) }
        testSetupHelper.updateBrand(brand.token) { it.copy(forbidsBusinessUseBuyers = true) }

        val expectedMessage = stringTranslator.get(
            LocaleKey.FRENCH,
            "cart.brand_cart_checkout.disclaimer.business_use_buyer_restriction.message",
        )

        with(retailer.getBrandCarts().brandCarts.single()) {
            assertThat(checkoutTooltip!!.message).isEqualTo(expectedMessage)
        }

        with(retailer.getCart().brandCarts.single()) {
            assertThat(state).isEqualTo(PLATFORM_RESTRICTED_BUSINESS_USE_BUYERS)
            assertThat(disclaimers.single().message).isEqualTo(expectedMessage)
        }
    }

    @Test
    @RunJobs
    fun `prepack items remain when brand restricts region`() {
        val priceSetup: PriceBuilder.() -> Unit = {
            wholesalePriceCents(10_00L)
            retailPriceCents(20_00L)
        }
        val prepackProduct = productBuilderProvider.get()
            .addProductOptionVariant("size", "S", priceSetup = priceSetup)
            .addProductOptionVariant("size", "M", priceSetup = priceSetup)
            .build(brand)

        val prepack = prePackTestUtils.makePrePackFrom2OptionProduct(
            product = prepackProduct.productEvent,
            productOption1 = prepackProduct.options[0],
            productOption2 = prepackProduct.options[1],
        )

        retailer.addPrePackToCart(prepack.token, quantity = 6L)

        testSetupHelper.updateBrand(brand.token) { event ->
            event.copy(restrictedGeoConstraints = listOf(USA_GEOCONSTRAINT))
        }

        autoResolutionEngine.autoResolveCartItemIssues(retailer.cartToken, brand.token, skipReasonsForNonPrepackItems = setOf())

        val prepackItems = retailer.getCart().getAllCartItems().filter { it.productCollectionToken != null }
        assertThat(prepackItems.single().quantity).isEqualTo(6L)
    }

    private fun assertBrandCartHasNoDisclaimer() {
        assertThat(retailer.getCartListSummary().brandTokensReadyToCheckout.single()).isEqualTo(brand.token.id)

        with(retailer.getBrandCarts().brandCarts.single()) {
            assertThat(disableCheckoutButton).isFalse()
            assertThat(checkoutTooltip).isNull()
        }

        with(retailer.getCart().getAllCartItems()) {
            assertThat(this.map { it.productToken!!.toToken<PRODUCT>() }).containsExactlyInAnyOrderElementsOf(productTokens)
            assertThat(this).allMatch { it.itemUpdates.isEmpty() }
        }
    }

    private fun assertBrandCartHasDisclaimer(message: String, expectedState: BrandCartV2.State) {
        assertThat(retailer.getCartListSummary().brandTokensReadyToCheckout).isEmpty()

        with(retailer.getBrandCarts().brandCarts.single()) {
            assertThat(disableCheckoutButton).isTrue()
            assertThat(checkoutTooltip!!).matchesBrandRestrictionTooltip(message)
        }

        with(retailer.getCart().brandCarts.single()) {
            assertThat(state).isEqualTo(expectedState)
            assertThat(disclaimers.single()).matchesBrandRestrictionDisclaimer(message)

            assertThat(cartItems.values.map { it.productToken!!.toToken<PRODUCT>() })
                .containsExactlyInAnyOrderElementsOf(productTokens)
        }

        actionScopedRequestInformationProvider.asMobileClient("ios") {
            assertThat(retailer.getCart().brandCarts.single().state).isEqualTo(BLOCKED_EXCLUSIVITY)
        }
    }
}

private fun ObjectAssert<Disclaimer>.matchesBrandRestrictionDisclaimer(message: String) {
    satisfies { disclaimer ->
        assertThat(disclaimer.message).isEqualTo(message)
        assertThat(disclaimer.backgroundColor).isEqualTo("#F7F7F7")
        assertThat(disclaimer.helpLink).isNull()
        assertThat(disclaimer.helpText).isNull()
    }
}

private fun ObjectAssert<Tooltip>.matchesBrandRestrictionTooltip(message: String) {
    satisfies { tooltip ->
        assertThat(tooltip.message).isEqualTo(message)
        assertThat(tooltip.ctaUrl).isNull()
        assertThat(tooltip.ctaText).isNull()
    }
}
