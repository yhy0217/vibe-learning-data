package com.faire.carts.v2.checkout_summary.producers

import com.faire.common.Token
import com.faire.common.TokenType.ADDRESS
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.TokenType.INSTRUMENT_LINK
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.RETAILER_STORE
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.session.FakeRetailerSessionData
import com.faire.core.session.SessionDataProvider
import com.faire.proto.carts.LoadStrategy
import com.faire.proto.data.CartItem
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.ItemCustomization
import com.faire.proto.data.PaymentTerm
import com.faire.proto.data.ProtoEstimateShippingOptions
import com.faire.proto.data.ProtoOrderBody
import com.faire.proto.data.Retailer
import com.faire.proto.data.ShippingEstimatePolicy
import com.faire.proto.data.ShippingMethod
import com.faire.proto.data.ShippingMethod.ShippingMethodType
import com.faire.proto.retailers.free_shipping.InsiderBrandBenefits
import com.faire.retailers.discovery_speed.DiscoverySpeedBundleH127XpResolverTestFactory
import com.faire.retailers.discovery_speed.DiscoverySpeedXpSetting
import com.faire.settings.FakeSettings
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import java.time.Duration

@TagProductArea(ProductArea.CHECKOUT)
internal class CheckoutSummaryOrderBodyFactoryTest {
    private val brandToken = Token.generate<BRAND>()
    private val settings = FakeSettings.create(definitions = setOf(DiscoverySpeedXpSetting))
    private val retailerSessionData = FakeRetailerSessionData(retailerToken = Token.generate<RETAILER>())
    private val sessionDataProvider = mockk<SessionDataProvider> {
        every { get() } returns retailerSessionData
    }
    private val factory = CheckoutSummaryOrderBodyFactory(
        shippingCacheResolver = CheckoutSummaryWave2ShippingCacheResolver(
            discoverySpeedBundleH127XpResolver = DiscoverySpeedBundleH127XpResolverTestFactory.create(settings),
            sessionDataProvider = sessionDataProvider,
        ),
    )

    @BeforeEach
    fun setUp() {
        settings.reset()
        stubWave2Xp()
    }

    @Test
    fun `sends the checkout request fields`() {
        stubWave2Xp()
        val cartToken = Token.generate<CART>()
        val addressToken = Token.generate<ADDRESS>()
        val instrumentLinkToken = Token.generate<INSTRUMENT_LINK>()
        val storeToken = Token.generate<RETAILER_STORE>()
        val benefits = InsiderBrandBenefits()

        val body = create(
            cartToken = cartToken,
            insiderMembershipAndBenefitsData = InsiderMembershipAndBenefitsData(
                insiderBenefitsByBrand = mapOf(brandToken to benefits),
                insiderMembershipState = Retailer.InsiderMembershipState.ACTIVE,
            ),
            shippingAddressToken = addressToken,
            instrumentLinkToken = instrumentLinkToken,
            selectedRetailerStore = storeToken,
            requestedShipDatesByBrandToken = mapOf(brandToken.id to 123L),
            promoCodes = listOf("PROMO"),
            selectedPaymentTerm = PaymentTerm.NET60,
            shippingEstimatePolicy = ShippingEstimatePolicy.EASYPOST_GUARANTEED_FULL,
            isDutiesTaxesFeesRefreshEnabled = true,
            recoverFromUnpaid = true,
            fromEnrollmentModal = true,
        )

        assertThat(body.cartToken).isEqualTo(cartToken.id)
        assertThat(body.displayCurrencyCode).isEqualTo("EUR")
        assertThat(body.shippingAddressToken).isEqualTo(addressToken.id)
        assertThat(body.instrumentLinkToken).isEqualTo(instrumentLinkToken.id)
        assertThat(body.selectedRetailerStore).isEqualTo(storeToken.id)
        assertThat(body.useStoreDefaultShippingAddressFallback).isTrue()
        assertThat(body.brandsByToken).isEmpty()
        assertThat(body.insiderBenefitsByBrandToken).isEqualTo(mapOf(brandToken.id to benefits))
        val options = checkNotNull(body.options)
        assertThat(options.requestedShipDatesByBrandToken).isEqualTo(mapOf(brandToken.id to 123L))
        assertThat(options.promoCodes).containsExactly("PROMO")
        assertThat(options.validatePromoCodesOnPrimary).isTrue()
        assertThat(options.estimateIndividualOrders).isFalse()
        assertThat(options.refreshDutiesTaxesFees).isTrue()
        assertThat(options.cartDisclaimers).isNull()
        val checkoutSummary = checkNotNull(options.checkoutSummary)
        assertThat(checkoutSummary.selectedPaymentTerm).isEqualTo(PaymentTerm.NET60)
        assertThat(checkoutSummary.insiderMembershipState).isEqualTo(Retailer.InsiderMembershipState.ACTIVE)
        assertThat(checkoutSummary.insiderCheckout?.recoverFromUnpaid).isTrue()
        assertThat(checkoutSummary.insiderCheckout?.fromEnrollmentModal).isTrue()
    }

    @Test
    fun `sends items without customizations`() {
        stubWave2Xp()
        val item = CartItem(
            token = Token.generate<CART_ITEM>().id,
            customizations = listOf(ItemCustomization(token = "customization")),
        )

        val body = create(cartItems = listOf(item))

        assertThat(body.mainCartItems).containsExactly(item.copy(customizations = listOf()))
        assertThat(body.additionalIndividualCartItems).isEmpty()
    }

    @Test
    fun `estimates shipping with the resolved policy and no Faire-funded skip`() {
        stubWave2Xp()

        val estimateOptions = checkNotNull(
            create(shippingEstimatePolicy = ShippingEstimatePolicy.EASYPOST_GUARANTEED_PRELOAD)
                .options?.estimateShippingOptions,
        )

        assertThat(estimateOptions.estimateShipping).isTrue()
        assertThat(estimateOptions.shippingEstimatePolicy).isEqualTo(ShippingEstimatePolicy.EASYPOST_GUARANTEED_PRELOAD)
        assertThat(estimateOptions.isUpfunnel).isFalse()
        assertThat(estimateOptions.skipFaireFundedGuaranteedShipping).isFalse()
    }

    @Test
    fun `writes the shipping estimate cache outside the interstitial`() {
        stubWave2Xp()

        assertThat(estimateOptions(isCheckoutInterstitial = false).cacheShippingEstimate).isTrue()
        assertThat(estimateOptions(isCheckoutInterstitial = true).cacheShippingEstimate).isFalse()
    }

    @Test
    fun `does not write the shipping estimate cache on a perf dark read`() {
        stubWave2Xp()

        assertThat(estimateOptions(isPerfDarkRead = true).cacheShippingEstimate).isFalse()
    }

    @Test
    fun `reads the shipping estimate cache only in the interstitial when wave 2 xp is off`() {
        stubWave2Xp()
        assertThat(estimateOptions(isCheckoutInterstitial = false).useCachedShippingEstimate).isFalse()
        assertThat(estimateOptions(isCheckoutInterstitial = true).useCachedShippingEstimate).isTrue()
    }

    @ParameterizedTest
    @ValueSource(booleans = [false, true])
    fun `gates checkout summary shipping estimate cache reads on wave 2 xp`(isWave2Enabled: Boolean) {
        stubWave2Xp(wave2Enabled = isWave2Enabled)

        val nonInterstitialOptions = estimateOptions(isCheckoutInterstitial = false)
        assertThat(nonInterstitialOptions.useCachedShippingEstimate).isEqualTo(isWave2Enabled)
        assertThat(nonInterstitialOptions.maxCacheEntryAgeMillis).isEqualTo(
            if (isWave2Enabled) Duration.ofMinutes(20).toMillis() else null,
        )

        val interstitialOptions = estimateOptions(isCheckoutInterstitial = true)
        assertThat(interstitialOptions.useCachedShippingEstimate).isTrue()
        assertThat(interstitialOptions.maxCacheEntryAgeMillis).isNull()
    }

    @ParameterizedTest
    @ValueSource(booleans = [false, true])
    fun `perf dark reads evaluate wave 2 xp read-only without recording assignment`(isWave2Enabled: Boolean) {
        stubWave2Xp(wave2Enabled = isWave2Enabled)

        val estimateOptions = checkNotNull(
            factory.create(
                cartToken = Token.generate(),
                cartItems = listOf(),
                insiderMembershipAndBenefitsData = InsiderMembershipAndBenefitsData(
                    insiderBenefitsByBrand = mapOf(),
                    insiderMembershipState = Retailer.InsiderMembershipState.NOT_ELIGIBLE,
                ),
                shippingAddressToken = null,
                instrumentLinkToken = null,
                selectedRetailerStore = null,
                requestedShipDatesByBrandToken = mapOf(),
                promoCodes = listOf(),
                shippingMethod = null,
                selectedPaymentTerm = null,
                shippingEstimatePolicy = ShippingEstimatePolicy.GUARANTEED_FULL,
                displayCurrency = CurrencyUnit.EUR,
                isDutiesTaxesFeesRefreshEnabled = false,
                isCheckoutInterstitial = false,
                isPerfDarkRead = true,
                recoverFromUnpaid = null,
                fromEnrollmentModal = false,
                loadStrategy = null,
                itemTotalByBrand = mapOf(),
            ).options?.estimateShippingOptions,
        )

        with(estimateOptions) {
            assertThat(cacheShippingEstimate).isFalse()
            assertThat(useCachedShippingEstimate).isEqualTo(isWave2Enabled)
            assertThat(maxCacheEntryAgeMillis).isEqualTo(
                if (isWave2Enabled) Duration.ofMinutes(20).toMillis() else null,
            )
        }
        settings.assertNoAssignments(DiscoverySpeedXpSetting.DISCOVERY_SPEED_BUNDLE_WAVE_2_XP_261205)
        settings.assertNoAssignments(DiscoverySpeedXpSetting.DISCOVERY_SPEED_BUNDLE_H127_XP_261215)
    }

    @Test
    fun `requests the Insider upsell only for Insider shipping`() {
        stubWave2Xp()
        val insiderShipping = ShippingMethod(type = ShippingMethodType.INSIDER)
        val standardShipping = ShippingMethod(type = ShippingMethodType.STANDARD)

        assertThat(create(shippingMethod = insiderShipping).options?.withInsiderBenefitUpsell).isTrue()
        assertThat(create(shippingMethod = standardShipping).options?.withInsiderBenefitUpsell).isFalse()
        assertThat(create(shippingMethod = null).options?.withInsiderBenefitUpsell).isFalse()
        assertThat(create(shippingMethod = insiderShipping).options?.checkoutSummary?.shippingMethod)
            .isEqualTo(insiderShipping)
    }

    @Test
    fun `sends the checkout upsell arbitration inputs`() {
        stubWave2Xp()
        val itemTotal = moneyOf(100_00L, CurrencyUnit.USD)

        val checkoutSummary = checkNotNull(
            create(
                isCheckoutInterstitial = true,
                loadStrategy = LoadStrategy.PRELOAD,
                itemTotalByBrand = mapOf(brandToken to itemTotal),
            ).options?.checkoutSummary,
        )

        assertThat(checkoutSummary.loadStrategy).isEqualTo(LoadStrategy.PRELOAD)
        assertThat(checkoutSummary.isCheckoutInterstitial).isTrue()
        assertThat(checkoutSummary.itemTotalByBrandToken).isEqualTo(mapOf(brandToken.id to itemTotal))
    }

    @Test
    fun `sends a full load strategy when the client sent none`() {
        stubWave2Xp()

        val checkoutSummary = checkNotNull(create(loadStrategy = null).options?.checkoutSummary)

        assertThat(checkoutSummary.loadStrategy).isEqualTo(LoadStrategy.FULL)
        assertThat(checkoutSummary.isCheckoutInterstitial).isFalse()
    }

    private fun estimateOptions(
        isCheckoutInterstitial: Boolean = false,
        isPerfDarkRead: Boolean = false,
    ): ProtoEstimateShippingOptions {
        val body = create(isCheckoutInterstitial = isCheckoutInterstitial, isPerfDarkRead = isPerfDarkRead)
        return checkNotNull(body.options?.estimateShippingOptions)
    }

    private fun stubWave2Xp(wave2Enabled: Boolean = false) {
        settings.writeConfiguration(DiscoverySpeedXpSetting.DISCOVERY_SPEED_BUNDLE_WAVE_2_XP_261205) {
            abTest(controlValue = false, treatmentValue = true) {
                traffic = ONE_HUNDRED_PERCENT
                treatmentRatio = if (wave2Enabled) ONE_HUNDRED_PERCENT else ZERO_PERCENT
            }
        }
        settings.writeConfiguration(DiscoverySpeedXpSetting.DISCOVERY_SPEED_BUNDLE_H127_XP_261215) {
            abTest(controlValue = false, treatmentValue = true) {
                traffic = ZERO_PERCENT
                treatmentRatio = FIFTY_PERCENT
            }
        }
    }

    private fun create(
        cartToken: Token<CART> = Token.generate(),
        cartItems: List<CartItem> = listOf(),
        insiderMembershipAndBenefitsData: InsiderMembershipAndBenefitsData = InsiderMembershipAndBenefitsData(
            insiderBenefitsByBrand = mapOf(),
            insiderMembershipState = Retailer.InsiderMembershipState.NOT_ELIGIBLE,
        ),
        shippingAddressToken: Token<ADDRESS>? = null,
        instrumentLinkToken: Token<INSTRUMENT_LINK>? = null,
        selectedRetailerStore: Token<RETAILER_STORE>? = null,
        requestedShipDatesByBrandToken: Map<String, Long> = mapOf(),
        promoCodes: List<String> = listOf(),
        shippingMethod: ShippingMethod? = null,
        selectedPaymentTerm: PaymentTerm? = null,
        shippingEstimatePolicy: ShippingEstimatePolicy = ShippingEstimatePolicy.GUARANTEED_FULL,
        isDutiesTaxesFeesRefreshEnabled: Boolean = false,
        isCheckoutInterstitial: Boolean = false,
        isPerfDarkRead: Boolean = false,
        recoverFromUnpaid: Boolean? = null,
        fromEnrollmentModal: Boolean = false,
        loadStrategy: LoadStrategy? = null,
        itemTotalByBrand: Map<Token<BRAND>, FaireMoney> = mapOf(),
    ): ProtoOrderBody {
        return factory.create(
            cartToken = cartToken,
            cartItems = cartItems,
            insiderMembershipAndBenefitsData = insiderMembershipAndBenefitsData,
            shippingAddressToken = shippingAddressToken,
            instrumentLinkToken = instrumentLinkToken,
            selectedRetailerStore = selectedRetailerStore,
            requestedShipDatesByBrandToken = requestedShipDatesByBrandToken,
            promoCodes = promoCodes,
            shippingMethod = shippingMethod,
            selectedPaymentTerm = selectedPaymentTerm,
            shippingEstimatePolicy = shippingEstimatePolicy,
            displayCurrency = CurrencyUnit.EUR,
            isDutiesTaxesFeesRefreshEnabled = isDutiesTaxesFeesRefreshEnabled,
            isCheckoutInterstitial = isCheckoutInterstitial,
            isPerfDarkRead = isPerfDarkRead,
            recoverFromUnpaid = recoverFromUnpaid,
            fromEnrollmentModal = fromEnrollmentModal,
            loadStrategy = loadStrategy,
            itemTotalByBrand = itemTotalByBrand,
        )
    }
}
