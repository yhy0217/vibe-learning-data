package com.faire.product_promo_messages

import com.faire.address.Country
import com.faire.address.LatLong
import com.faire.common.Token
import com.faire.common.TokenType.ADDRESS
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.PREPACK
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.RETAILER
import com.faire.core.inject.seedMapEntry
import com.faire.core.jobqueue.JobRequiresOptInForTest.Category.LAYOUT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.core.session.TestSessionDataProvider
import com.faire.core.time.TestClock
import com.faire.exclusivity.TestExclusivityCRUDService
import com.faire.exclusivity_agreement.exclusivity_map.ExclusivityDynamoFetcher
import com.faire.layout.MembershipTestUtils
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.users.RetailerUserTester
import com.faire.pdp.PdpSetting.PDP_EXCLUSIVITY_SHIPPING_ROW_261022
import com.faire.pdp.ProductPageSetting.PDP_INFO_HIERARCHY_REDESIGN_ATF_260810
import com.faire.product_detail_page.producers.ExclusivityAgreementStateProducerGraph
import com.faire.products.inventory.InventoryQuantity.Quantity
import com.faire.proto.data.Address
import com.faire.proto.data.BasicUser
import com.faire.proto.data.Brand
import com.faire.proto.data.BrandShippingZone.GeographyShippingZone.ShippingRegion
import com.faire.proto.data.BrandShippingZone.ShippingRateCard
import com.faire.proto.data.BrandShippingZone.ShippingRateCard.ShippingRateTier
import com.faire.proto.data.BrandShippingZone.ShippingRateCard.WeightCondition
import com.faire.proto.data.ExclusivityAgreement
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.FreeShippingInformation
import com.faire.proto.data.FulfilledByFaireStatusType.NOT_ENROLLED
import com.faire.proto.data.InformationMessage
import com.faire.proto.data.InformationMessage.Type.BRAND_PROMO
import com.faire.proto.data.InformationMessage.Type.EXCLUSIVITY_ACTIVE
import com.faire.proto.data.InformationMessage.Type.EXCLUSIVITY_AVAILABLE
import com.faire.proto.data.InformationMessage.Type.EXCLUSIVITY_PROMO_BANNER
import com.faire.proto.data.InformationMessage.Type.GUARANTEED_FREE_SHIPPING_THRESHOLD
import com.faire.proto.data.InformationMessage.Type.INSIDER_UPSELL
import com.faire.proto.data.Product
import com.faire.proto.data.Retailer
import com.faire.proto.data.User
import com.faire.proto.data.UserRole
import com.faire.proto.exclusivity_agreement.client.ExclusivityAvailabilityState
import com.faire.proto.measurements.MassUnit.POUNDS
import com.faire.retailers.RadiusCalculator
import com.faire.retailers.insider.InsiderCoreSetting.AVAILABLE_MEMBERSHIP_OPTIONS
import com.faire.retailers.insider.MembershipEligibility
import com.faire.settings.ExclusivitySetting.ENABLE_EXCLUSIVITY_AGREEMENTS_FOR_RETAILERS_230915
import com.faire.settings.Settings
import com.faire.settings.SettingsMutator
import com.faire.test.RunJobs
import com.faire.vendor.amazon.dynamodb.DynamoDBKeySchema
import com.faire.vendor.amazon.dynamodb.DynamoDBTableFactory
import com.faire.vendor.amazon.dynamodb.FakeFaireDynamoDBClient
import com.faire.vendor.amazon.dynamodb.recreateTable
import jakarta.inject.Inject
import misk.Action
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit.USD
import org.joda.time.DateTime
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.params.provider.EnumSource
import org.junit.jupiter.params.provider.ValueSource
import java.util.Optional

private const val PROMO_MINIMUM_CENTS = 10_00L
private const val GUARANTEED_FREE_SHIPPING_THRESHOLD_CENTS = 500_00L
private const val PROMO_DISCOUNT_BPS = 1_000L
private val RETAILER_CREATED_AT = DateTime(2026, 3, 4, 5, 6)
private const val BRAND_MAP_TABLE = "shared.brand_ordered_h3_indexes"
private const val BRICK_AND_MORTAR = "Brick and mortar retail store"
private val SAN_FRANCISCO = LatLong(latitude = 37.7749, longitude = -122.4194)

/**
 * Covers the substitutions the Layout port makes against the monolith, rather than the promo-message content
 * itself. The load-bearing one is the active-cart read: the monolith calls `CartClient.fetchByToken` over RPC,
 * and multi-region Layout must serve the same answer from the replicated `cart_items` table.
 */
@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_PROMOS)
internal class RealProductPromoMessagesServiceTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var sessionDataProvider: TestSessionDataProvider

    @Inject
    private lateinit var service: ProductPromoMessagesService

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var radiusCalculator: RadiusCalculator

    @Inject
    private lateinit var faireDynamoDBClient: FakeFaireDynamoDBClient

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var membershipTestUtils: MembershipTestUtils

    @Inject
    private lateinit var exclusivityAgreementStateProducerGraph: ExclusivityAgreementStateProducerGraph

    @Inject
    private lateinit var exclusivityDynamoFetcher: ExclusivityDynamoFetcher

    @Inject
    private lateinit var exclusivityCRUDService: TestExclusivityCRUDService

    @Inject
    private lateinit var dynamoDBTableFactory: DynamoDBTableFactory

    @Inject
    private lateinit var settings: Settings

    /**
     * The discriminating test for the CartClient -> CartItemQueries substitution. Both carts produce a
     * BRAND_PROMO message, so asserting on the type alone would pass even if the cart were never read; the
     * applied-promo state only shows up in the message text, so that is what is compared.
     */
    @Test
    fun `the replicated cart contents change the brand promo message`() {
        val meetsMinimum = givenBrandWithPromo()
        givenCartItem(meetsMinimum, priceCents = PROMO_MINIMUM_CENTS)
        val belowMinimum = givenBrandWithPromo()
        givenCartItem(belowMinimum, priceCents = PROMO_MINIMUM_CENTS - 1)

        val meetsMinimumText = brandPromoText(getPromoMessages(meetsMinimum))
        val belowMinimumText = brandPromoText(getPromoMessages(belowMinimum))

        assertThat(meetsMinimumText).isNotNull()
        assertThat(belowMinimumText).isNotNull()
        assertThat(meetsMinimumText).isNotEqualTo(belowMinimumText)
    }

    @Test
    fun `a sales paused cart item does not count toward the promo minimum`() {
        val pausedItemMeetsMinimum = givenBrandWithPromo()
        val pausedProductToken = testSetupHelper.createProductForBrand(
            brandToken = pausedItemMeetsMinimum.brandToken,
            state = Product.State.SALES_PAUSED,
        ).token
        givenCartItem(pausedItemMeetsMinimum, priceCents = PROMO_MINIMUM_CENTS, productToken = pausedProductToken)
        val belowMinimum = givenBrandWithPromo()
        givenCartItem(belowMinimum, priceCents = PROMO_MINIMUM_CENTS - 1)

        val pausedItemText = brandPromoText(getPromoMessages(pausedItemMeetsMinimum))

        assertThat(pausedItemText).isNotNull()
        assertThat(pausedItemText).isEqualTo(brandPromoText(getPromoMessages(belowMinimum)))
    }

    @Test
    fun `a sales paused display cart item counts toward the promo minimum`() {
        val displayItemMeetsMinimum = givenBrandWithPromo()
        val displayProduct = testSetupHelper.createProductForBrand(
            brandToken = displayItemMeetsMinimum.brandToken,
            state = Product.State.SALES_PAUSED,
            merchandisingType = Product.MerchandisingType.DISPLAY,
        )
        givenCartItem(displayItemMeetsMinimum, priceCents = PROMO_MINIMUM_CENTS, productToken = displayProduct.token)
        val forSaleItemMeetsMinimum = givenBrandWithPromo()
        givenCartItem(forSaleItemMeetsMinimum, priceCents = PROMO_MINIMUM_CENTS)

        assertThat(brandPromoText(getPromoMessages(displayItemMeetsMinimum)))
            .isNotNull()
            .isEqualTo(brandPromoText(getPromoMessages(forSaleItemMeetsMinimum)))
    }

    @Test
    fun `a prepack with insufficient stock for one size does not count toward the promo minimum`() {
        val fixture = givenBrandWithPromo()
        val product = testSetupHelper.createProductForBrand(brandToken = fixture.brandToken)
        val small = testSetupHelper.createProductOption(productToken = product.token, brandToken = fixture.brandToken)
        val large = testSetupHelper.createProductOption(productToken = product.token, brandToken = fixture.brandToken)
        val prepack = testSetupHelper.createPrepackForProductOptions(product, listOf(small.token to 1L, large.token to 2L))
        testSetupHelper.setProductOptionAvailableQuantity(small, Quantity(1))
        testSetupHelper.setProductOptionAvailableQuantity(large, Quantity(1))
        givenCartItem(
            fixture = fixture,
            priceCents = PROMO_MINIMUM_CENTS,
            productToken = product.token,
            productOptionToken = small.token,
            prepackToken = prepack.token,
        )

        val belowMinimum = givenBrandWithPromo()
        givenCartItem(belowMinimum, priceCents = PROMO_MINIMUM_CENTS - 1)

        val soldOutPrepackText = brandPromoText(getPromoMessages(fixture))
        assertThat(soldOutPrepackText).isNotNull()
        assertThat(soldOutPrepackText).isEqualTo(brandPromoText(getPromoMessages(belowMinimum)))
    }

    @Test
    fun `a retailer with no cart still gets the brand promo message`() {
        val fixture = givenBrandWithPromo(withCart = false)

        val messages = getPromoMessages(fixture)

        assertThat(messages.map { it.type }).contains(BRAND_PROMO)
    }

    @Test
    fun `an area-blocked retailer keeps its exclusivity state without getting a message`() {
        settingsMutator.writeSingleValue(ENABLE_EXCLUSIVITY_AGREEMENTS_FOR_RETAILERS_230915, true)
        settingsMutator.writeSingleValue(PDP_INFO_HIERARCHY_REDESIGN_ATF_260810, false)
        val fixture = givenExclusivityAvailableRetailer()
        val otherHolder = createBrickAndMortarSanFranciscoRetailer()
        seedAgreementForBrand(
            retailerToken = otherHolder.token,
            brandToken = fixture.brandToken,
            state = ExclusivityAgreement.State.ACTIVE,
            seedDynamo = true,
        )
        val exclusivityTypes = setOf(EXCLUSIVITY_PROMO_BANNER, EXCLUSIVITY_AVAILABLE)

        val (assembly, infoTextMessages) = withSession(fixture.owner) {
            getPromoAssembly(fixture) to getInfoTextMessages(fixture)
        }

        assertThat(assembly.exclusivity?.state).isEqualTo(ExclusivityAvailabilityState.State.BLOCKED)
        assertThat(assembly.messages.map { it.type }).doesNotContainAnyElementsOf(exclusivityTypes)
        assertThat(infoTextMessages.map { it.type }).doesNotContainAnyElementsOf(exclusivityTypes)
    }

    @Test
    fun `on mobile ATF-off the exclusivity message leads the brand promos when exclusivity shipping row is off`() {
        settingsMutator.writeSingleValue(PDP_INFO_HIERARCHY_REDESIGN_ATF_260810, false)
        settingsMutator.writeSingleValue(PDP_EXCLUSIVITY_SHIPPING_ROW_261022, false)
        val fixture = givenExclusivityAvailableRetailer()

        val (promoMessages, infoTextMessages) = withSession(fixture.owner, isMobileApp = true) {
            getPromoMessages(fixture) to getInfoTextMessages(fixture)
        }

        val promoTypes = promoMessages.map { it.type }
        assertThat(promoTypes).containsSubsequence(EXCLUSIVITY_PROMO_BANNER, BRAND_PROMO)
        assertThat(infoTextMessages.map { it.type }).doesNotContain(EXCLUSIVITY_PROMO_BANNER, EXCLUSIVITY_AVAILABLE)
    }

    @Test
    fun `on mobile ATF-off the exclusivity message stays out of promo messages and info texts`() {
        settingsMutator.writeSingleValue(PDP_INFO_HIERARCHY_REDESIGN_ATF_260810, false)
        settingsMutator.writeSingleValue(PDP_EXCLUSIVITY_SHIPPING_ROW_261022, true)
        val fixture = givenExclusivityAvailableRetailer()

        val (promoMessages, infoTextMessages) = withSession(fixture.owner, isMobileApp = true) {
            getPromoMessages(fixture, suppressBannersUnderAboveTheFoldRedesign = true) to
                getInfoTextMessages(fixture)
        }

        val promoTypes = promoMessages.map { it.type }
        assertThat(promoTypes).contains(BRAND_PROMO)
        assertThat(promoTypes).doesNotContain(EXCLUSIVITY_PROMO_BANNER, EXCLUSIVITY_AVAILABLE)
        assertThat(infoTextMessages.map { it.type }).doesNotContain(EXCLUSIVITY_PROMO_BANNER, EXCLUSIVITY_AVAILABLE)
    }

    @Test
    fun `on web the exclusivity message is an info text and stays out of the promo messages`() {
        val fixture = givenExclusivityAvailableRetailer()

        val (promoMessages, infoTextMessages) = withSession(fixture.owner, isMobileApp = false) {
            getPromoMessages(fixture) to getInfoTextMessages(fixture)
        }

        assertThat(promoMessages.map { it.type }).doesNotContain(EXCLUSIVITY_AVAILABLE, EXCLUSIVITY_PROMO_BANNER)
        assertThat(infoTextMessages.map { it.type }).contains(EXCLUSIVITY_AVAILABLE)
    }

    @ParameterizedTest
    @CsvSource(
        "false, true, DEFAULT",
        "true, true, DEFAULT",
        "false, false, BOTTOM",
        "true, false, BOTTOM",
    )
    fun `insider upsell banner position follows exclusivity availability`(
        isMobileApp: Boolean,
        exclusivityEnabled: Boolean,
        expectedPosition: InformationMessage.Position,
    ) {
        settingsMutator.writeSingleValue(PDP_INFO_HIERARCHY_REDESIGN_ATF_260810, false)
        settingsMutator.writeSingleValue(PDP_EXCLUSIVITY_SHIPPING_ROW_261022, false)
        settingsMutator.writeSingleValue(ENABLE_EXCLUSIVITY_AGREEMENTS_FOR_RETAILERS_230915, exclusivityEnabled)
        val fixture = givenInsiderEligibleExclusivityRetailer()

        val messages = withSession(fixture.owner, isMobileApp = isMobileApp) { getPromoMessages(fixture) }

        assertThat(messages.single { it.type == INSIDER_UPSELL }.position).isEqualTo(expectedPosition)
    }

    @ParameterizedTest
    @ValueSource(booleans = [false, true])
    fun `insider upsell banner uses BOTTOM position when exclusivity is enabled but retailer is area-blocked`(
        isMobileApp: Boolean,
    ) {
        settingsMutator.writeSingleValue(PDP_INFO_HIERARCHY_REDESIGN_ATF_260810, false)
        settingsMutator.writeSingleValue(PDP_EXCLUSIVITY_SHIPPING_ROW_261022, false)
        settingsMutator.writeSingleValue(ENABLE_EXCLUSIVITY_AGREEMENTS_FOR_RETAILERS_230915, true)
        val fixture = givenInsiderEligibleExclusivityRetailer()
        val otherHolder = createBrickAndMortarSanFranciscoRetailer()
        seedAgreementForBrand(
            retailerToken = otherHolder.token,
            brandToken = fixture.brandToken,
            state = ExclusivityAgreement.State.ACTIVE,
            seedDynamo = true,
        )

        val (exclusivityState, messages) = withSession(fixture.owner, isMobileApp = isMobileApp) {
            exclusivityAgreementStateProducerGraph.produces(fixture.brandToken)[fixture.brandToken] to
                getPromoMessages(fixture)
        }

        assertThat(exclusivityState).isEqualTo(ExclusivityAvailabilityState.State.BLOCKED)
        assertThat(messages.single { it.type == INSIDER_UPSELL }.position).isEqualTo(InformationMessage.Position.BOTTOM)
    }

    @ParameterizedTest
    @EnumSource(value = ExclusivityAgreement.State::class, names = ["ACTIVE", "PENDING"])
    fun `active and pending holders are never blocked through the exclusivity producer graph while same-cell neighbours are`(
        state: ExclusivityAgreement.State,
    ) {
        val holderFixture = givenActiveExclusivityWithOrder(
            itemsTotalMinor = 1_000_00,
            state = state,
            seedDynamo = true,
        )
        val neighbourOwner = createBrickAndMortarSanFranciscoRetailer()
        val neighbourFixture = holderFixture.copy(
            retailerToken = neighbourOwner.token,
            retailer = holderFixture.retailer.copy(token = neighbourOwner.token.id),
            owner = neighbourOwner,
        )
        val expectedState = if (state == ExclusivityAgreement.State.ACTIVE) {
            ExclusivityAvailabilityState.State.ACTIVE
        } else {
            ExclusivityAvailabilityState.State.PENDING
        }

        val (holderGraphState, holderInfoTexts) = withSession(holderFixture.owner, isMobileApp = false) {
            exclusivityAgreementStateProducerGraph.produces(holderFixture.brandToken)[holderFixture.brandToken] to
                getInfoTextMessages(holderFixture)
        }
        val (neighbourGraphState, neighbourInfoTexts) = withSession(neighbourFixture.owner, isMobileApp = false) {
            exclusivityAgreementStateProducerGraph.produces(neighbourFixture.brandToken)[neighbourFixture.brandToken] to
                getInfoTextMessages(neighbourFixture)
        }

        assertThat(holderGraphState).isEqualTo(expectedState)
        assertThat(holderInfoTexts.map { it.type }).contains(EXCLUSIVITY_ACTIVE)
        assertThat(neighbourGraphState).isEqualTo(ExclusivityAvailabilityState.State.BLOCKED)
        assertThat(neighbourInfoTexts.map { it.type }).doesNotContain(
            EXCLUSIVITY_ACTIVE,
            EXCLUSIVITY_AVAILABLE,
            EXCLUSIVITY_PROMO_BANNER,
        )
    }

    @Test
    fun `active exclusivity spend-met copy switches to renewal countdown within three months of expiry`() {
        val fixture = givenActiveExclusivityWithOrder(itemsTotalMinor = 1_000_00)

        val moreThanThreeMonthsText = withSession(fixture.owner, isMobileApp = false) {
            getInfoTextMessages(fixture).single { it.type == EXCLUSIVITY_ACTIVE }.text
        }

        clock.advanceMonths(8)
        val withinThreeMonthsText = withSession(fixture.owner, isMobileApp = false) {
            getInfoTextMessages(fixture).single { it.type == EXCLUSIVITY_ACTIVE }.text
        }

        assertThat(moreThanThreeMonthsText).contains("Exclusivity spend met")
        assertThat(withinThreeMonthsText).contains("Renew exclusivity for another 12 months")
    }

    @ParameterizedTest
    @CsvSource(
        "false, 100000, true",
        "false, , false",
        "true, 100000, true",
        "true, , false",
    )
    fun `active exclusivity message requires backfilled commitment spend on web and mobile`(
        isMobileApp: Boolean,
        itemsTotalMinor: Long?,
        expectExclusivityMessage: Boolean,
    ) {
        settingsMutator.writeSingleValue(PDP_INFO_HIERARCHY_REDESIGN_ATF_260810, false)
        settingsMutator.writeSingleValue(PDP_EXCLUSIVITY_SHIPPING_ROW_261022, false)
        val fixture = givenActiveExclusivityWithOrder(itemsTotalMinor = itemsTotalMinor)

        val messageTypes = withSession(fixture.owner, isMobileApp = isMobileApp) {
            if (isMobileApp) {
                getPromoMessages(fixture).map { it.type }
            } else {
                getInfoTextMessages(fixture).map { it.type }
            }
        }

        if (expectExclusivityMessage) {
            val expectedType = if (isMobileApp) EXCLUSIVITY_PROMO_BANNER else EXCLUSIVITY_ACTIVE
            assertThat(messageTypes).contains(expectedType)
        } else {
            assertThat(messageTypes).doesNotContain(
                EXCLUSIVITY_ACTIVE,
                EXCLUSIVITY_AVAILABLE,
                EXCLUSIVITY_PROMO_BANNER,
            )
        }
    }

    @Test
    fun `a dated brand promo carries the brand page promo modal`() {
        val fixture = givenBrandWithPromo(endAt = clock.currentDateTime().plusDays(7))

        val assembly = service.getProductPromoMessages(
            retailer = fixture.retailer,
            productToken = fixture.productToken,
            brand = fixture.brand,
            brandMinimum = null,
            suppressBannersUnderAboveTheFoldRedesign = false,
            includeBrandPromoModalInfo = true,
        )

        assertThat(assembly.messages.map { it.type }).contains(BRAND_PROMO)
        assertThat(assembly.brandPromoModalInfo?.description).contains(fixture.brand.name!!)
    }

    @Test
    fun `a logged-out session still gets the brand promo message`() {
        val fixture = givenBrandWithPromo()
        sessionDataProvider.setLoggedOutUser()

        val messages = service.getProductPromoMessages(
            retailer = null,
            productToken = fixture.productToken,
            brand = fixture.brand,
            brandMinimum = null,
            suppressBannersUnderAboveTheFoldRedesign = false,
        ).messages

        assertThat(messages.map { it.type }).contains(BRAND_PROMO)
    }

    @Test
    fun `a brand session gets a promo available only in the brand's ships-from country`() {
        val brandEvent = testSetupHelper.createBrand(basedInCountry = Country.USA, shipsFromCountry = Country.CAN)
        val productEvent = testSetupHelper.createProductForBrand(brandToken = brandEvent.token)
        val promo = testSetupHelper.createBrandPromo(
            countries = setOf(Country.CAN),
            minimumAmount = moneyOf(PROMO_MINIMUM_CENTS, USD),
            discountBps = PROMO_DISCOUNT_BPS,
        )
        testSetupHelper.createBrandPromoCollection(brandToken = brandEvent.token, childPromos = listOf(promo))
        val sessionData = sessionDataProvider.setBrandUser(brandToken = brandEvent.token)

        val messages = actionScopedRequestInformationProvider.withRequestInformationOverride(
            enterActionScope = true,
            otherSeedMapData = mapOf(seedMapEntry(Optional.of(sessionData)), seedMapEntry(Optional.empty<Action>())),
        ) {
            service.getProductPromoMessages(
                retailer = null,
                productToken = productEvent.token,
                brand = Brand(token = brandEvent.token.id, name = "Test Brand", fulfilledByFaireStatus = NOT_ENROLLED),
                brandMinimum = null,
                suppressBannersUnderAboveTheFoldRedesign = false,
            ).messages
        }

        assertThat(messages.map { it.type }).contains(BRAND_PROMO)
    }

    /**
     * The suppression is `suppressBannersUnderAboveTheFoldRedesign && isAboveTheFoldRedesignEnabled()`, so with
     * the experiment off the parameter alone must not drop anything. [withSession] covers the treatment half.
     */
    @Test
    fun `asking for suppression outside the experiment changes nothing`() {
        val fixture = givenBrandWithPromo()
        settingsMutator.writeSingleValue(PDP_INFO_HIERARCHY_REDESIGN_ATF_260810, false)

        assertThat(
            getPromoMessages(fixture, suppressBannersUnderAboveTheFoldRedesign = true).map { it.type },
        ).contains(BRAND_PROMO)
    }

    /**
     * Endpoint 1's producer passes `hideBrandPromoFreeShipping = true` while endpoint 2 uses the default `false`,
     * and the feature spec makes preserving both call shapes a MUST -- collapsing them changes what either
     * endpoint renders. Nothing else in this suite exercises the parameter, so without this a port that ignored
     * it entirely would still go green.
     *
     * The promo here offers only free shipping, so hiding it leaves nothing to describe and the BRAND_PROMO
     * message drops out entirely rather than being reworded.
     */
    @Test
    fun `hideBrandPromoFreeShipping drops a promo whose only benefit was free shipping`() {
        val fixture = givenBrandWithFreeShippingPromo()

        val shown = brandPromoText(getPromoMessages(fixture, hideBrandPromoFreeShipping = false))
        val hidden = brandPromoText(getPromoMessages(fixture, hideBrandPromoFreeShipping = true))

        assertThat(shown).isNotNull()
        assertThat(hidden).isNull()
    }

    /**
     * The treatment half of the gate above, and the reason [withSession] exists.
     *
     * Under the experiment a caller passing `suppressBannersUnderAboveTheFoldRedesign = true` gets back only the
     * insider and Faire Source banners; the brand promo is dropped along with everything else the redesign
     * re-parses elsewhere. Asserting that BRAND_PROMO disappears is what distinguishes this from the control
     * case — the same call, the same fixture, only the session and the setting differ.
     */
    @Test
    fun `suppression under the redesign drops the brand promo but keeps the exclusivity state`() {
        val fixture = givenExclusivityAvailableRetailer()
        settingsMutator.writeSingleValue(ENABLE_EXCLUSIVITY_AGREEMENTS_FOR_RETAILERS_230915, true)
        settingsMutator.writeSingleValue(PDP_INFO_HIERARCHY_REDESIGN_ATF_260810, true)

        val (unsuppressed, suppressed) = withSession(fixture.owner) {
            getPromoAssembly(fixture) to getPromoAssembly(fixture, suppressBannersUnderAboveTheFoldRedesign = true)
        }

        assertThat(unsuppressed.messages.map { it.type }).contains(BRAND_PROMO)
        assertThat(suppressed.exclusivity?.state).isEqualTo(ExclusivityAvailabilityState.State.AVAILABLE)
        assertThat(suppressed.messages.map { it.type }).doesNotContain(BRAND_PROMO)
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `the guaranteed free shipping message renders its copy`() {
        val fixture = givenRetailerWithGuaranteedFreeShipping()

        val guaranteed = withSession {
            getPromoMessages(fixture).single { it.type == GUARANTEED_FREE_SHIPPING_THRESHOLD }
        }

        assertThat(guaranteed.text).isNotBlank()
        assertThat(guaranteed.tooltip).isNotBlank()
    }

    private fun brandPromoText(messages: List<InformationMessage>): String? =
        messages.firstOrNull { it.type == BRAND_PROMO }?.text

    private fun getPromoMessages(
        fixture: PromoFixture,
        suppressBannersUnderAboveTheFoldRedesign: Boolean = false,
        hideBrandPromoFreeShipping: Boolean = false,
    ): List<InformationMessage> = getPromoAssembly(
        fixture,
        suppressBannersUnderAboveTheFoldRedesign,
        hideBrandPromoFreeShipping,
    ).messages

    private fun getPromoAssembly(
        fixture: PromoFixture,
        suppressBannersUnderAboveTheFoldRedesign: Boolean = false,
        hideBrandPromoFreeShipping: Boolean = false,
    ): ProductPromoMessagesAssembly = service.getProductPromoMessages(
        retailer = fixture.retailer,
        productToken = fixture.productToken,
        brand = fixture.brand,
        brandMinimum = null,
        hideBrandPromoFreeShipping = hideBrandPromoFreeShipping,
        suppressBannersUnderAboveTheFoldRedesign = suppressBannersUnderAboveTheFoldRedesign,
    )

    private fun getInfoTextMessages(fixture: PromoFixture): List<InformationMessage> = service.getProductInfoTextMessages(
        retailer = fixture.retailer,
        productToken = fixture.productToken,
        brand = fixture.brand,
        brandMinimum = null,
    )

    private fun givenExclusivityAvailableRetailer(): PromoFixture {
        faireDynamoDBClient.createTable(
            tableName = BRAND_MAP_TABLE,
            key = DynamoDBKeySchema(partitionKeyName = "brand_token", sortKeyName = "h3_index"),
        )
        val owner = createBrickAndMortarSanFranciscoRetailer()
        val fixture = givenBrandWithPromo()
        return fixture.copy(
            retailerToken = owner.token,
            retailer = fixture.retailer.copy(token = owner.token.id),
            owner = owner,
        )
    }

    private fun createBrickAndMortarSanFranciscoRetailer(): RetailerUserTester {
        val owner = retailerUserTesterFactory.create(
            bestAddressH3Index = radiusCalculator.getValidatedH3FromLatLong(
                SAN_FRANCISCO.latitude,
                SAN_FRANCISCO.longitude,
            )!!,
            businessType = BRICK_AND_MORTAR,
        )
        val addressToken = Token.generate<ADDRESS>()
        testSetupHelper.createAddress(
            token = addressToken,
            latitude = SAN_FRANCISCO.latitude,
            longitude = SAN_FRANCISCO.longitude,
            retailerToken = owner.token,
        )
        testSetupHelper.createRetailerStore(retailerToken = owner.token, storefrontAddressToken = addressToken)
        return owner
    }

    private fun givenInsiderEligibleExclusivityRetailer(): PromoFixture {
        val fixture = givenExclusivityAvailableRetailer()
        settingsMutator.writeSingleValue(
            setting = AVAILABLE_MEMBERSHIP_OPTIONS,
            value = membershipTestUtils.allMembershipsByName,
        )
        membershipTestUtils.grantMembershipEligibility(
            retailerToken = fixture.retailerToken,
            bucketCode = MembershipEligibility.NAM_V4_LOW,
        )
        testSetupHelper.addInsiderBenefitsForRetailer(
            retailerToken = fixture.retailerToken,
            brandToken = fixture.brandToken,
            freeShippingReason = FreeShippingInformation.FreeShippingReason.INSIDER_MEMBERSHIP3_BY_RELATIONSHIP,
        )
        return fixture.copy(
            retailer = fixture.retailer.copy(firstOrderAt = RETAILER_CREATED_AT.millis),
        )
    }

    private fun givenActiveExclusivityWithOrder(
        itemsTotalMinor: Long?,
        state: ExclusivityAgreement.State = ExclusivityAgreement.State.ACTIVE,
        seedDynamo: Boolean = false,
    ): PromoFixture {
        val fixture = givenExclusivityAvailableRetailer()
        seedAgreementForBrand(
            retailerToken = fixture.retailerToken,
            brandToken = fixture.brandToken,
            state = state,
            seedDynamo = seedDynamo,
        )
        testSetupHelper.createBrandOrder(
            retailerToken = fixture.retailerToken,
            brandToken = fixture.brandToken,
            createdAt = clock.currentDateTime().minusDays(1),
            retailerItemsTotalAfterItemLevelDiscountMinor = itemsTotalMinor,
            retailerBrandFundedOrderLevelDiscountsMinor = 0,
            retailerCurrency = USD,
        )
        return fixture
    }

    private fun seedAgreementForBrand(
        retailerToken: Token<RETAILER>,
        brandToken: Token<BRAND>,
        state: ExclusivityAgreement.State,
        seedDynamo: Boolean,
    ) {
        val now = clock.currentDateTime()
        val sanFranciscoH3 = radiusCalculator.getValidatedH3FromLatLong(
            SAN_FRANCISCO.latitude,
            SAN_FRANCISCO.longitude,
        )!!
        val agreement = testSetupHelper.createExclusivityAgreement(
            retailerToken = retailerToken,
            brandToken = brandToken,
            state = state,
            startAt = now.minusMonths(2),
            endAt = now.plusMonths(10),
            applicableGeoIndex = sanFranciscoH3,
            minimumSpend = FaireMoney(amountCents = 1_000_00, currency = USD.code),
        )
        if (seedDynamo) {
            dynamoDBTableFactory.recreateTable(
                tableName = exclusivityDynamoFetcher.dynamoTableEntry.tableName,
                key = exclusivityDynamoFetcher.dynamoTableEntry.getKeySchema(),
            )
            val originH3 = radiusCalculator.decodeToH3StringFormat(sanFranciscoH3)
            val impactedH3Indexes = radiusCalculator.getRawH3IndexesBasedOnZoneData(
                h3Index = originH3,
                faireProtectionZoneParameters = radiusCalculator.getDefaultProtectionZoneData(null, settings),
            )
            exclusivityCRUDService.addAgreementToNodes(
                originIndex = originH3,
                brandToken = brandToken,
                agreementToken = agreement.token,
                h3Indexes = impactedH3Indexes,
            )
        }
    }

    private fun givenBrandWithPromo(withCart: Boolean = true, endAt: DateTime? = null): PromoFixture {
        val retailerToken = Token.generate<RETAILER>()
        val cartToken = Token.generate<CART>()
        sessionDataProvider.setRetailerUser(retailerToken = retailerToken)

        val brandEvent = testSetupHelper.createBrand()
        val brandToken = brandEvent.token
        val productEvent = testSetupHelper.createProductForBrand(brandToken = brandToken)

        val promo = testSetupHelper.createBrandPromo(
            minimumAmount = moneyOf(PROMO_MINIMUM_CENTS, USD),
            discountBps = PROMO_DISCOUNT_BPS,
        )
        testSetupHelper.createBrandPromoCollection(brandToken = brandToken, childPromos = listOf(promo), endAt = endAt)

        return PromoFixture(
            retailerToken = retailerToken,
            cartToken = cartToken,
            brandToken = brandToken,
            productToken = productEvent.token,
            retailer = Retailer(
                token = retailerToken.id,
                activeCartToken = if (withCart) cartToken.id else null,
                country = "USA",
                currency = USD.code,
                createdAt = RETAILER_CREATED_AT.millis,
            ),
            brand = Brand(
                token = brandToken.id,
                name = "Test Brand",
                fulfilledByFaireStatus = NOT_ENROLLED,
            ),
        )
    }

    private fun givenBrandWithFreeShippingPromo(minimumCents: Long = PROMO_MINIMUM_CENTS): PromoFixture {
        val retailerToken = Token.generate<RETAILER>()
        val cartToken = Token.generate<CART>()
        sessionDataProvider.setRetailerUser(retailerToken = retailerToken)

        val brandEvent = testSetupHelper.createBrand()
        val brandToken = brandEvent.token
        val productEvent = testSetupHelper.createProductForBrand(brandToken = brandToken)

        val promo = testSetupHelper.createBrandPromo(
            minimumAmount = moneyOf(minimumCents, USD),
            freeShipping = true,
        )
        testSetupHelper.createBrandPromoCollection(brandToken = brandToken, childPromos = listOf(promo))

        return PromoFixture(
            retailerToken = retailerToken,
            cartToken = cartToken,
            brandToken = brandToken,
            productToken = productEvent.token,
            retailer = Retailer(
                token = retailerToken.id,
                country = "USA",
                currency = USD.code,
                createdAt = RETAILER_CREATED_AT.millis,
            ),
            brand = Brand(
                token = brandToken.id,
                name = "Test Brand",
                fulfilledByFaireStatus = NOT_ENROLLED,
            ),
        )
    }

    /**
     * Runs [block] inside an action scope carrying a retailer session.
     *
     * Layout's integration harness binds `TestSessionDataProviderType.ACTION_SCOPE`, whose `set` is a no-op by
     * design — `setRetailerUser` returns a `SessionData` but stores nothing, and `get` reads the Misk action
     * scope instead. Anything that resolves the session, whether through `getOrThrow()` or the
     * `RetailerSessionData` the redesign gate needs, therefore requires the session *seeded into a scope*
     * rather than merely "set". Seeding it is all that is required; no plumbing is missing.
     */
    private fun <T> withSession(
        owner: RetailerUserTester? = null,
        isMobileApp: Boolean = false,
        block: () -> T,
    ): T {
        val sessionData = owner?.let {
            sessionDataProvider.set(
                user = BasicUser(
                    type = User.Type.USER,
                    token = it.userToken.id,
                    retailerToken = it.token.id,
                    roles = listOf(UserRole.RETAILER),
                ),
            )
        } ?: sessionDataProvider.setRetailerUser()
        val seedMap = mapOf(seedMapEntry(Optional.of(sessionData)), seedMapEntry(Optional.empty<Action>()))
        if (isMobileApp) {
            return actionScopedRequestInformationProvider.asMobileClient(
                enterActionScope = true,
                otherSeedMapData = seedMap,
                block = block,
            )
        }
        return actionScopedRequestInformationProvider.withRequestInformationOverride(
            enterActionScope = true,
            otherSeedMapData = seedMap,
            block = block,
        )
    }

    private fun givenRetailerWithGuaranteedFreeShipping(): PromoFixture {
        val fixture = givenBrandWithFreeShippingPromo(
            minimumCents = GUARANTEED_FREE_SHIPPING_THRESHOLD_CENTS * 2,
        )

        testSetupHelper.createShippingRegion(country = Country.USA)
        testSetupHelper.createBrandShippingZone(
            brandToken = fixture.brandToken,
            shippingRateCard = ShippingRateCard(
                cardPricingType = ShippingRateCard.CardPricingType.FLAT_RATE_RULES,
                shippingRateTiers = listOf(
                    ShippingRateTier(
                        pricingInfo = ShippingRateCard.PricingInfo(
                            pricingType = ShippingRateCard.RateTierPricingType.FLAT_RATE_TIER,
                            flatRatePricing = moneyOf(50_00L, USD),
                        ),
                        weightCondition = WeightCondition(minValue = 0f, massUnit = POUNDS),
                    ),
                ),
            ),
            shippingRegions = listOf(ShippingRegion(country = Country.USA.iso3166alpha3)),
            freeShippingThresholdMinor = GUARANTEED_FREE_SHIPPING_THRESHOLD_CENTS,
        )

        return fixture.copy(
            retailer = fixture.retailer.copy(defaultShippingAddress = Address(country = Country.USA.name)),
        )
    }

    private fun givenCartItem(
        fixture: PromoFixture,
        priceCents: Long,
        productToken: Token<PRODUCT> = fixture.productToken,
        productOptionToken: Token<PRODUCT_OPTION> = Token.generate(),
        prepackToken: Token<PREPACK>? = null,
    ) {
        testSetupHelper.createCartItemEvent(
            cartToken = fixture.cartToken,
            brandToken = fixture.brandToken,
            retailerToken = fixture.retailerToken,
            productToken = productToken,
            productOptionToken = productOptionToken,
            quantity = 1L,
            price = moneyOf(priceCents, USD),
            productCollectionToken = prepackToken,
        )
    }

    private data class PromoFixture(
        val retailerToken: Token<RETAILER>,
        val cartToken: Token<CART>,
        val brandToken: Token<BRAND>,
        val productToken: Token<PRODUCT>,
        val retailer: Retailer,
        val brand: Brand,
        val owner: RetailerUserTester? = null,
    )
}
