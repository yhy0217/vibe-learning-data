package com.faire.product

import com.faire.address.AddressFixtures.LUXEMBOURG_ADDRESS
import com.faire.address.AddressFixtures.USA_ADDRESS
import com.faire.address.AddressFixtures.USA_ADDRESS_TEXAS
import com.faire.brand.ImportShipmentInfoGenerator
import com.faire.brand.promos.BrandPromoCollectionFetcher
import com.faire.brand.promos.BrandPromoDescriptions
import com.faire.brand.promos.BrandPromoDiscountMatcher
import com.faire.brand.promos.FaireFundedPromo
import com.faire.brand.promos.FaireFundedPromoService
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_PROMO_COLLECTION
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.core.cache.WireCache
import com.faire.core.cache.getProduct
import com.faire.core.localization.FakeEnglishStringTranslator
import com.faire.core.localization.MergedResourceBundleCacheResetter
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.session.FakeRetailerSessionData
import com.faire.core.session.SessionDataProvider
import com.faire.localization.CurrencyLocaleKey
import com.faire.localization.MoneyFormatter
import com.faire.localization.MoneyFormatter.ShowCents
import com.faire.localization.StringTranslator
import com.faire.money.FakeMoneyChanger
import com.faire.pdp.ProductPageSetting.PDP_INFO_HIERARCHY_REDESIGN_ATF_260810
import com.faire.proto.data.Address
import com.faire.proto.data.Brand
import com.faire.proto.data.BrandPromo
import com.faire.proto.data.BrandPromoCollection
import com.faire.proto.data.BrandPromoCollection.ProductShipAvailability
import com.faire.proto.data.BrandPromoCollection.ProductShipAvailability.ALL_PRODUCTS
import com.faire.proto.data.BrandPromoCollection.ProductShipAvailability.ONLY_IMMEDIATE_PRODUCTS
import com.faire.proto.data.FaireFundedPromo.PromoType.NEW_ARRIVALS_FREE_SHIPPING
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.FreeShippingInformation.FreeShippingReason
import com.faire.proto.data.FulfilledByFaireStatusType
import com.faire.proto.data.InformationMessage
import com.faire.proto.data.InformationMessage.Type.BRAND_PROMO
import com.faire.proto.data.InformationMessage.Type.GUARANTEED_FREE_SHIPPING_THRESHOLD
import com.faire.proto.data.InformationMessage.Type.INSIDER_UPSELL
import com.faire.proto.data.InformationMessage.Type.SHIPS_FROM
import com.faire.proto.data.Membership
import com.faire.proto.data.Product
import com.faire.proto.data.ProductOrderabilityCounts
import com.faire.proto.data.Retailer
import com.faire.retailers.insider.CoreInsiderBrandLabelBuilder
import com.faire.settings.BackendTestSettingsModule
import com.faire.settings.Settings
import com.faire.settings.SettingsMutator
import com.faire.shipments.CoreShipmentSetting.EXCLUDE_GFS_FROM_FREE_SHIPPING_DEDUP_261020
import com.faire.shipments.FreeShippingReasonAndInfo
import com.faire.shipments.FreeShippingService
import com.faire.shipments.ShippingAddressResolver
import com.faire.shipments.cost_prediction.BrandLowestTierFreeShippingPromoFetcher
import com.faire.shipments.cost_prediction.BrandShippingZoneFetcher
import com.faire.test.FaireTestRule
import io.mockk.every
import io.mockk.mockk
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit.EUR
import org.joda.money.CurrencyUnit.GBP
import org.joda.money.CurrencyUnit.USD
import org.junit.Before
import org.junit.Rule
import org.junit.Test

@TagProductArea(ProductArea.BRAND_PROMOS)
internal class ProductPromoMessagesFreeShippingHidingTest {
    @get:Rule
    val rule: FaireTestRule = FaireTestRule.Builder()
        .extraModules(BackendTestSettingsModule())
        .build()

    @Inject private lateinit var settings: Settings
    @Inject private lateinit var settingsMutator: SettingsMutator

    private val retailerToken = Token.generate<RETAILER>()
    private val brandToken = Token.generate<BRAND>()
    private val productToken = Token.generate<PRODUCT>()
    private val cartToken = Token.generate<CART>()

    private val brand = Brand(
        token = brandToken.id,
        name = "Test Brand",
        fulfilledByFaireStatus = FulfilledByFaireStatusType.NOT_ENROLLED,
    )
    private val retailer = Retailer(
        token = retailerToken.id,
        createdAt = 1L,
        country = "USA",
        currency = "USD",
        activeCartToken = cartToken.id,
    )

    private val shipsFromMessage = InformationMessage(type = SHIPS_FROM, text = "Ships from United States")
    private val countryOnlyFraAddress = Address(country = "FRA")

    private val brandPromoCollectionFetcher = mockk<BrandPromoCollectionFetcher>()
    private val brandPromoDescriptions = mockk<BrandPromoDescriptions>()
    private val brandPromoDiscountMatcher = mockk<BrandPromoDiscountMatcher>()
    private val importShipmentInfoGenerator = mockk<ImportShipmentInfoGenerator>()
    private val shippingRateCardFetcher = mockk<BrandShippingZoneFetcher>()
    private val shippingAddressResolver = mockk<ShippingAddressResolver>(relaxed = true)
    private val brandLowestTierFetcher = mockk<BrandLowestTierFreeShippingPromoFetcher>()
    private val faireFundedPromoService = mockk<FaireFundedPromoService>()
    private val insiderBrandLabelBuilder = mockk<CoreInsiderBrandLabelBuilder>(relaxed = true)
    private val moneyChanger = FakeMoneyChanger()
    private val moneyFormatter = mockk<MoneyFormatter>()
    private val stringTranslator: StringTranslator = FakeEnglishStringTranslator()
    private val sessionDataProvider = mockk<SessionDataProvider>()
    private val wireCache = mockk<WireCache>()
    private val freeShippingService = mockk<FreeShippingService>(relaxed = true)
    private val zoneMinByAddress = mutableMapOf<Address, FaireMoney?>()

    private var capturedPromoDetails: List<BrandPromoDescriptions.BrandPromoDetails> = listOf()

    @Before
    fun setUp() {
        settingsMutator.writeSingleValue(PDP_INFO_HIERARCHY_REDESIGN_ATF_260810, false)
        settingsMutator.writeSingleValue(EXCLUDE_GFS_FROM_FREE_SHIPPING_DEDUP_261020, false)
        moneyChanger.conversionRateRetriever.reset()
        zoneMinByAddress.clear()
        MergedResourceBundleCacheResetter().reset()

        val sessionData = FakeRetailerSessionData(retailerToken = retailerToken)
        every { sessionDataProvider.get() } returns sessionData
        every { sessionDataProvider.getOrThrow() } returns sessionData

        every { moneyFormatter.format(any(), any(), any()) } answers {
            MoneyFormatter.formatWithLocale(
                currencyLocaleKey = CurrencyLocaleKey.USA_ENGLISH,
                money = firstArg(),
                showCurrencySymbol = secondArg(),
                showCents = thirdArg(),
            )
        }

        givenProduct(preorderableOptions = 0L, immediatelyOrderableOptions = 5L)
        givenFreeShippingPromo(ALL_PRODUCTS)
        every { brandPromoDiscountMatcher.match(any<BrandPromo>(), any(), any()) } answers { firstArg() }
        every {
            brandPromoDescriptions.getDescriptionWithAppliedPromo(
                retailer = any(),
                brandPromoDetails = any(),
                faireFundedPromo = any(),
                hasInsiderFreeShipping = any(),
                showFreeShippingOrderMinimum = any(),
            )
        } answers {
            capturedPromoDetails = secondArg()
            capturedPromoDetails.takeIf { it.isNotEmpty() }?.let { "Free shipping" }
        }

        givenShippingAndDutiesMessages()
        givenResolvedAddress(USA_ADDRESS_TEXAS)
        every {
            shippingRateCardFetcher.getGuaranteedFreeShippingZoneMinAmount(
                brandToken = any(),
                shippingAddress = any(),
            )
        } answers {
            zoneMinByAddress[secondArg()]
        }
        every {
            brandLowestTierFetcher.hasLowerBrandPromoDetailsFreeShippingThanFreeShippingThreshold(
                freeShippingMinimums = any(),
                brandGuaranteedFreeShippingThresholdAmount = any(),
            )
        } returns false
        givenFaireFundedPromo(null)
        every { freeShippingService.wouldApplyFreeShippingDedup(any(), any()) } returns false
    }

    private fun givenProduct(preorderableOptions: Long, immediatelyOrderableOptions: Long) {
        every { wireCache.getProduct(productToken) } returns Product(
            token = productToken.id,
            brandToken = brandToken.id,
            productOrderabilityCounts = ProductOrderabilityCounts(
                preorderableOptionsCount = preorderableOptions,
                immediatelyOrderableOptionsCount = immediatelyOrderableOptions,
            ),
        )
    }

    private fun givenFreeShippingPromo(
        shipAvailability: ProductShipAvailability,
        minimumCents: Long = 500_00L,
        discountCents: Long? = null,
    ) {
        every {
            brandPromoCollectionFetcher.getExposedEligiblePromotionsForBrandAndRetailer(
                brandToken = brandToken,
                retailerToken = retailerToken,
            )
        } returns listOf(
            BrandPromoCollection(
                token = Token.generate<BRAND_PROMO_COLLECTION>().id,
                promos = listOf(
                    BrandPromo(
                        minimumCents = minimumCents,
                        minimumAmount = moneyOf(minimumCents, USD),
                        discountCents = discountCents,
                        freeShipping = true,
                        shipAvailability = shipAvailability,
                    ),
                ),
            ),
        )
    }

    private fun givenShippingAndDutiesMessages(vararg messages: InformationMessage) {
        every {
            importShipmentInfoGenerator.getShippingAndDutiesMessages(
                retailer = any(),
                brand = any(),
                isProductPage = any(),
                isGeneratingInfoText = any(),
            )
        } returns messages.toList()
    }

    private fun givenResolvedAddress(address: Address) {
        every { shippingAddressResolver.resolveAddress(any()) } returns address
    }

    private fun givenGuaranteedFreeShippingThreshold(
        amount: FaireMoney?,
        address: Address = USA_ADDRESS_TEXAS,
    ) {
        zoneMinByAddress[address] = amount
    }

    private fun givenFaireFundedPromo(promo: FaireFundedPromo?) {
        every {
            faireFundedPromoService.getFaireFundedPromos(brandTokens = any(), retailer = any())
        } returns if (promo == null) mapOf() else mapOf(brandToken to promo)
    }

    private fun givenInsiderBanner(
        style: InformationMessage.Style?,
        type: InformationMessage.Type? = null,
    ) {
        every {
            insiderBrandLabelBuilder.buildPdpInsiderBanner(any(), any(), any(), any(), any(), any(), any())
        } returns style?.let {
            InformationMessage(
                text = "Insider",
                style = it,
                type = type ?: InformationMessage.Type.INSIDER_UNDER_THRESHOLD,
            )
        }
    }

    private fun formatted(money: FaireMoney): String =
        MoneyFormatter.formatWithLocale(
            currencyLocaleKey = CurrencyLocaleKey.USA_ENGLISH,
            money = money,
            showCents = ShowCents.NEVER,
        )

    private fun assertGuaranteedFreeShippingMessage(
        messages: List<InformationMessage>,
        threshold: FaireMoney,
    ) {
        val formattedMoney = formatted(threshold)
        with(messages.single { it.type == GUARANTEED_FREE_SHIPPING_THRESHOLD }) {
            assertThat(style).isEqualTo(InformationMessage.Style.REGULAR)
            assertThat(text).isEqualTo(
                stringTranslator.get("pdp.guaranteed_free_shipping.title", formattedMoney),
            )
            assertThat(textColor).isEqualTo("#333333")
            assertThat(tooltip).isEqualTo(
                stringTranslator.get("brand_view.guaranteed_free_shipping_threshold_address", formattedMoney),
            )
            assertThat(tooltipTitle).isEqualTo(
                stringTranslator.get("brand_view.guaranteed_free_shipping_threshold.short_title", formattedMoney),
            )
        }
    }

    private fun givenInsiderDedupApplies(retailer: Retailer) {
        every { freeShippingService.wouldApplyFreeShippingDedup(retailer, brand) } returns true
        val insiderReason = FreeShippingReasonAndInfo(FreeShippingReason.INSIDER_MEMBERSHIP_XB_SHIPPING)
        every { freeShippingService.getFreeShippingReason(retailer, setOf(brand)) } returns
            mapOf(brandToken to insiderReason)
        every {
            freeShippingService.getFreeShippingReasonPreferringBrandPromosForNonInsiders(retailer, setOf(brand))
        } returns mapOf(brandToken to insiderReason)
    }

    private fun promoMessages(
        hideBrandPromoFreeShipping: Boolean = false,
        retailer: Retailer = this.retailer,
    ): List<InformationMessage> {
        val service = ProductPromoMessagesServiceFixture.buildService(
            settings = settings,
            brandLowestTierFreeShippingPromoFetcher = brandLowestTierFetcher,
            brandPromoCollectionFetcher = brandPromoCollectionFetcher,
            brandPromoDescriptions = brandPromoDescriptions,
            brandPromoDiscountMatcher = brandPromoDiscountMatcher,
            faireFundedPromoService = faireFundedPromoService,
            freeShippingService = freeShippingService,
            importShipmentInfoGenerator = importShipmentInfoGenerator,
            insiderBrandLabelBuilder = insiderBrandLabelBuilder,
            moneyChanger = moneyChanger,
            moneyFormatter = moneyFormatter,
            sessionDataProvider = sessionDataProvider,
            shippingAddressResolver = shippingAddressResolver,
            shippingRateCardFetcher = shippingRateCardFetcher,
            stringTranslator = stringTranslator,
            wireCache = wireCache,
        )
        return service.getProductPromoMessages(
            retailer = retailer,
            productToken = productToken,
            brand = brand,
            brandMinimum = null,
            hideBrandPromoFreeShipping = hideBrandPromoFreeShipping,
            suppressBannersUnderAboveTheFoldRedesign = false,
            hasExclusivityPromoMessage = false,
        ).messages
    }

    private fun brandPromoKeptFreeShipping(): Boolean =
        capturedPromoDetails.single().maxPromoTierMatched.freeShipping == true

    @Test
    fun `brand promo keeps free shipping when nothing competes with it`() {
        givenInsiderBanner(null)

        promoMessages()

        assertThat(brandPromoKeptFreeShipping()).isTrue()
    }

    @Test
    fun `asap only free shipping promo keeps free shipping for an immediately orderable product`() {
        givenInsiderBanner(null)
        givenFreeShippingPromo(ONLY_IMMEDIATE_PRODUCTS)

        promoMessages()

        assertThat(brandPromoKeptFreeShipping()).isTrue()
    }

    @Test
    fun `asap only free shipping promo is filtered out for a fully preorderable product`() {
        givenInsiderBanner(null)
        givenProduct(preorderableOptions = 5L, immediatelyOrderableOptions = 0L)
        givenFreeShippingPromo(ONLY_IMMEDIATE_PRODUCTS)

        assertThat(promoMessages()).noneMatch { it.type == BRAND_PROMO }
        assertThat(capturedPromoDetails).isEmpty()
    }

    @Test
    fun `brand promo free shipping is hidden when the caller requests it`() {
        givenInsiderBanner(null)

        promoMessages(hideBrandPromoFreeShipping = true)

        assertThat(brandPromoKeptFreeShipping()).isFalse()
    }

    @Test
    fun `brand promo free shipping is hidden when shipping and duties messages exist`() {
        givenInsiderBanner(null)
        givenShippingAndDutiesMessages(shipsFromMessage)

        promoMessages()

        assertThat(brandPromoKeptFreeShipping()).isFalse()
    }

    @Test
    fun `brand promo free shipping is hidden when a guaranteed free shipping message is generated`() {
        givenInsiderBanner(null)
        givenGuaranteedFreeShippingThreshold(moneyOf(400_00L, USD))

        val messages = promoMessages()

        assertThat(messages).anyMatch { it.type == GUARANTEED_FREE_SHIPPING_THRESHOLD }
        assertThat(brandPromoKeptFreeShipping()).isFalse()
    }

    @Test
    fun `guaranteed free shipping message is not generated when a shipping message already exists`() {
        givenInsiderBanner(null)
        givenShippingAndDutiesMessages(shipsFromMessage)
        givenGuaranteedFreeShippingThreshold(moneyOf(400_00L, USD))

        assertThat(promoMessages()).noneMatch { it.type == GUARANTEED_FREE_SHIPPING_THRESHOLD }
    }

    @Test
    fun `guaranteed free shipping message is not generated when a faire funded promo has free shipping`() {
        givenInsiderBanner(null)
        givenGuaranteedFreeShippingThreshold(moneyOf(400_00L, USD))
        givenFaireFundedPromo(
            FaireFundedPromo(freeShipping = true, promoType = NEW_ARRIVALS_FREE_SHIPPING),
        )

        val messages = promoMessages()

        assertThat(messages).noneMatch { it.type == GUARANTEED_FREE_SHIPPING_THRESHOLD }
        assertThat(brandPromoKeptFreeShipping()).isTrue()
    }

    @Test
    fun `guaranteed free shipping message is not generated when a brand promo beats the guaranteed threshold`() {
        givenInsiderBanner(null)
        givenGuaranteedFreeShippingThreshold(moneyOf(400_00L, USD))
        every {
            brandLowestTierFetcher.hasLowerBrandPromoDetailsFreeShippingThanFreeShippingThreshold(
                freeShippingMinimums = any(),
                brandGuaranteedFreeShippingThresholdAmount = any(),
            )
        } returns true

        val messages = promoMessages()

        assertThat(messages).noneMatch { it.type == GUARANTEED_FREE_SHIPPING_THRESHOLD }
        assertThat(brandPromoKeptFreeShipping()).isTrue()
    }

    @Test
    fun `universal insider banner suppresses shipping and duties messages`() {
        givenInsiderBanner(InformationMessage.Style.REGULAR)
        givenShippingAndDutiesMessages(shipsFromMessage)

        assertThat(promoMessages()).noneMatch { it.type == SHIPS_FROM }
    }

    @Test
    fun `verbose insider banner leaves shipping and duties messages in place`() {
        givenInsiderBanner(InformationMessage.Style.PROMO)
        givenShippingAndDutiesMessages(shipsFromMessage)

        assertThat(promoMessages()).anyMatch { it.type == SHIPS_FROM }
    }

    @Test
    fun `guaranteed free shipping copy uses the converted retailer currency`() {
        givenInsiderBanner(null)
        givenGuaranteedFreeShippingThreshold(moneyOf(400_00L, USD))
        moneyChanger.conversionRateRetriever.configureRate(USD, GBP, 0.5)

        val messages = promoMessages(retailer = retailer.copy(currency = "GBP"))

        assertGuaranteedFreeShippingMessage(messages, moneyOf(200_00L, GBP))
        assertThat(brandPromoKeptFreeShipping()).isFalse()
    }

    @Test
    fun `guaranteed free shipping is generated from the resolved retailer address when a zone min amount exists`() {
        givenInsiderBanner(null)
        givenResolvedAddress(USA_ADDRESS)
        givenGuaranteedFreeShippingThreshold(moneyOf(400_00L, USD), USA_ADDRESS)
        givenGuaranteedFreeShippingThreshold(null, USA_ADDRESS_TEXAS)

        val messages = promoMessages()

        assertGuaranteedFreeShippingMessage(messages, moneyOf(400_00L, USD))
        assertThat(brandPromoKeptFreeShipping()).isFalse()
    }

    @Test
    fun `guaranteed free shipping is not generated when the resolved address has no matching zone min amount`() {
        givenInsiderBanner(null)
        givenResolvedAddress(countryOnlyFraAddress)
        givenGuaranteedFreeShippingThreshold(null, countryOnlyFraAddress)
        givenGuaranteedFreeShippingThreshold(moneyOf(400_00L, USD), USA_ADDRESS_TEXAS)

        val messages = promoMessages()

        assertThat(messages).noneMatch { it.type == GUARANTEED_FREE_SHIPPING_THRESHOLD }
        assertThat(brandPromoKeptFreeShipping()).isTrue()
    }

    @Test
    fun `guaranteed free shipping is generated for a country-level address when the zone min amount exists`() {
        givenInsiderBanner(null)
        givenResolvedAddress(LUXEMBOURG_ADDRESS)
        givenGuaranteedFreeShippingThreshold(moneyOf(200_00L, EUR), LUXEMBOURG_ADDRESS)
        givenGuaranteedFreeShippingThreshold(moneyOf(400_00L, USD), USA_ADDRESS_TEXAS)

        val messages = promoMessages(retailer = retailer.copy(currency = "EUR"))

        assertGuaranteedFreeShippingMessage(messages, moneyOf(200_00L, EUR))
        assertThat(brandPromoKeptFreeShipping()).isFalse()
    }

    @Test
    fun `brand promo flat amount remains when guaranteed free shipping wins`() {
        givenInsiderBanner(null)
        givenFreeShippingPromo(ALL_PRODUCTS, minimumCents = 500_00L, discountCents = 10_00L)
        givenGuaranteedFreeShippingThreshold(moneyOf(400_00L, USD))

        val messages = promoMessages()

        assertThat(messages).anyMatch { it.type == GUARANTEED_FREE_SHIPPING_THRESHOLD }
        assertThat(brandPromoKeptFreeShipping()).isFalse()
        with(capturedPromoDetails.single().maxPromoTierMatched) {
            assertThat(discountCents).isEqualTo(10_00L)
            assertThat(freeShipping).isFalse()
        }
    }

    @Test
    fun `guaranteed free shipping is hidden for an enrolled insider when dedup applies`() {
        val insiderRetailer = retailer.copy(
            memberships = listOf(Membership(type = Membership.Type.SELECT, active = true)),
        )
        givenInsiderBanner(InformationMessage.Style.REGULAR)
        givenGuaranteedFreeShippingThreshold(moneyOf(400_00L, USD))
        givenInsiderDedupApplies(insiderRetailer)

        assertThat(promoMessages(retailer = insiderRetailer))
            .noneMatch { it.type == GUARANTEED_FREE_SHIPPING_THRESHOLD }
    }

    @Test
    fun `guaranteed free shipping is hidden when an eligible insider upsell banner is shown`() {
        givenInsiderBanner(InformationMessage.Style.PROMO, type = INSIDER_UPSELL)
        givenGuaranteedFreeShippingThreshold(moneyOf(400_00L, USD))
        givenInsiderDedupApplies(retailer)

        val messages = promoMessages()

        assertThat(messages).noneMatch { it.type == GUARANTEED_FREE_SHIPPING_THRESHOLD }
        assertThat(messages.single { it.type == INSIDER_UPSELL }).isNotNull()
    }
}
