package com.faire.brand_page

import com.faire.address.AddressFixtures
import com.faire.address.Country
import com.faire.brand.BrandPageShippingDetailsBuilder.Companion.DE_MINIMIS_IMPACT_SECTION
import com.faire.brand.header.BrandViewHeaderShippingDetailsProducer
import com.faire.brand.promos.CondensedModalActionDisplayInfo
import com.faire.brand.promos.CondensedModalActionDisplayInfo.PromoModalDetails
import com.faire.brand.promos.PromoDisplayInfo
import com.faire.common.SupportArticle
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.common.UrlFactory
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.users.RetailerUserTester
import com.faire.localization.ExplicitLocaleStringTranslator
import com.faire.localization.LocaleKey
import com.faire.proto.data.Address
import com.faire.proto.data.ApplicableMembershipBenefits
import com.faire.proto.data.ApplicableMembershipBenefits.ApplicableMembershipBenefitType.INSIDER_FREE_DUTIES
import com.faire.proto.data.ApplicableMembershipBenefits.ApplicableMembershipBenefitType.INSIDER_FREE_DUTIES_WITH_THRESHOLD
import com.faire.proto.data.ApplicableMembershipBenefits.ApplicableMembershipBenefitType.INSIDER_FREE_SHIPPING
import com.faire.proto.data.ApplicableMembershipBenefits.ApplicableMembershipBenefitType.INSIDER_FREE_SHIPPING_WITH_THRESHOLD
import com.faire.proto.data.Brand
import com.faire.proto.data.ColorTokenKey
import com.faire.proto.data.FaireIcon
import com.faire.proto.data.FulfilledByFaireStatusType
import com.faire.proto.data.PromoDisplayText.PromoType.GUARANTEED_FREE_SHIPPING_THRESHOLD
import com.faire.proto.data.PromoDisplayText.PromoType.INSIDER_UPSELL_LABEL
import com.faire.proto.data.Retailer
import com.faire.proto.data.ShippingDetails
import com.faire.proto.data.ShippingDetails.ShippingDetailsModal.ShippingDetailsModalSection
import com.faire.proto.data.SlateTextStyle.TextDecorator
import com.faire.proto.data.TextStyleType
import com.faire.shipments.BrandShippingOriginEvent
import com.faire.shipments.BrandShippingPreferenceEvent
import com.faire.shipments.ShippingOriginManagedBy
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_PAGE)
internal class LayoutBrandPageShippingDetailsFactoryTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var factory: LayoutBrandPageShippingDetailsFactory

    @Inject
    private lateinit var headerShippingDetailsProducer: BrandViewHeaderShippingDetailsProducer

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var stringTranslator: ExplicitLocaleStringTranslator

    @Inject
    private lateinit var urlFactoryBuilderProvider: UrlFactory.Builder.Provider

    @Test
    fun `can get simple shipping details with no duties`() {
        val brandToken = seedBrand(shipsFrom = Country.CAN)
        val retailerUser = retailerUser(country = Country.CAN)

        val shippingDetails = build(
            brandToken,
            retailerUser,
            shipsToAddress = AddressFixtures.CANADA_ADDRESS_QUEBEC,
        )!!

        testAddressPathShippingDetails(shippingDetails, shippingInfoTextKey = null)
    }

    @Test
    fun `brands viewing their own shop can get shipping details`() {
        val brandToken = seedBrand(shipsFrom = Country.CAN)

        val shippingDetails = build(brandToken, retailerUser = null, shipsToAddress = null)!!

        testAddressPathShippingDetails(shippingDetails, shippingInfoTextKey = null)
    }

    @Test
    fun `can get simple shipping details with duties`() {
        val brandToken = seedBrand(shipsFrom = Country.CAN)
        val retailerUser = retailerUser(country = Country.GBR)

        val shippingDetails = build(brandToken, retailerUser, shipsToAddress = AddressFixtures.UK_ADDRESS)!!

        testAddressPathShippingDetails(
            shippingDetails,
            shippingInfoTextKey = "brand_view.shipping_details.modal.duties_message",
        )
        assertThat(shippingDetails.modal!!.sections).hasSize(1)
    }

    @Test
    fun `will get ddp whitelisted section instead of duties messaging`() {
        val brandToken = seedBrand(shipsFrom = Country.CAN)
        val retailerUser = retailerUser(country = Country.GBR)
        seedDdpWhitelisted(brandToken)

        val modal = build(brandToken, retailerUser, shipsToAddress = AddressFixtures.UK_ADDRESS)!!.modal!!
        assertThat(modal.sections).hasSize(2)

        with(modal.sections.first()) {
            assertThat(title!!.text).isEqualTo(shipsFromText("Canada"))
            assertThat(bodyTexts).isEmpty()
        }

        with(modal.sections[1]) {
            assertThat(title!!.style!!.decorators).containsExactly(TextDecorator.EMPHASIS)
            assertThat(title!!.text).isEqualTo("Delivered Duties Paid")
            assertThat(bodyTexts.single().text).isEqualTo("Duties and import fees are covered by the brand")
        }
    }

    @Test
    fun `will not get ddp whitelisted section when ships from and ships to countries are the same`() {
        val brandToken = seedBrand(shipsFrom = Country.CAN)
        val retailerUser = retailerUser(country = Country.CAN)
        seedDdpWhitelisted(brandToken)

        val shippingDetails = build(
            brandToken,
            retailerUser,
            shipsToAddress = AddressFixtures.CANADA_ADDRESS_QUEBEC,
        )!!

        testAddressPathShippingDetails(shippingDetails, shippingInfoTextKey = null)
        assertThat(shippingDetails.modal!!.sections).hasSize(1)
    }

    @Test
    fun `will not get ddp whitelisted section for EU to EU shipments where no duties apply`() {
        val brandToken = seedBrand(shipsFrom = Country.DEU, basedIn = Country.DEU)
        val retailerUser = retailerUser(country = Country.FRA)
        seedDdpWhitelisted(brandToken)

        val modal = build(
            brandToken,
            retailerUser,
            shipsToAddress = AddressFixtures.FRANCE_ADDRESS,
            shipsFromAddress = AddressFixtures.GERMANY_ADDRESS,
            basedIn = Country.DEU,
        )!!.modal!!

        assertThat(modal.sections).hasSize(1)
        with(modal.sections.first()) {
            assertThat(title!!.text).isEqualTo(shipsFromText("Germany"))
            assertThat(bodyTexts).isEmpty()
        }
    }

    @Test
    fun `european based-in brand shipping to north america gets usa duties messaging`() {
        val brandToken = seedBrand(shipsFrom = Country.CAN, basedIn = Country.DEU)
        val retailerUser = retailerUser(country = Country.USA)

        val shippingDetails = build(
            brandToken,
            retailerUser,
            shipsToAddress = AddressFixtures.USA_ADDRESS,
            shipsFromAddress = AddressFixtures.CANADA_ADDRESS_ONTARIO,
            basedIn = Country.DEU,
        )!!

        assertThat(shippingDetails.ctaText).isEqualTo("Shipping & duties")

        with(shippingDetails.modal!!.sections.first()) {
            assertThat(title!!.text).isEqualTo("Import fees may apply")
            assertThat(bodyTexts.single().text).isEqualTo(
                "This brand ships from Canada. Import duties may apply.",
            )
        }
    }

    @Test
    fun `will get updated shipping details for brand made in country`() {
        val brandToken = seedBrand(shipsFrom = Country.CAN)

        val shippingDetails = build(
            brandToken,
            retailerUser(country = Country.USA),
            shipsToAddress = AddressFixtures.USA_ADDRESS,
            madeIn = Country.GBR,
        )!!

        assertUsImportDutiesSection(shippingDetails, madeInCountries = "United Kingdom", shipsFromCountry = "Canada")
    }

    @Test
    fun `will get updated shipping details for one made in country`() {
        val brandToken = seedBrand(shipsFrom = Country.CAN, madeInCountries = setOf(Country.GBR))

        val shippingDetails = build(
            brandToken,
            retailerUser(country = Country.USA),
            shipsToAddress = AddressFixtures.USA_ADDRESS,
        )!!

        assertUsImportDutiesSection(shippingDetails, madeInCountries = "United Kingdom", shipsFromCountry = "Canada")
    }

    @Test
    fun `will get updated shipping details for 2 made in countries`() {
        val brandToken = seedBrand(shipsFrom = Country.CAN, madeInCountries = setOf(Country.GBR, Country.FRA))

        val shippingDetails = build(
            brandToken,
            retailerUser(country = Country.USA),
            shipsToAddress = AddressFixtures.USA_ADDRESS,
        )!!

        assertUsImportDutiesSection(
            shippingDetails,
            madeInCountries = "France and United Kingdom",
            shipsFromCountry = "Canada",
        )
    }

    @Test
    fun `will get updated shipping details for 3 made in countries`() {
        val brandToken = seedBrand(
            shipsFrom = Country.CAN,
            madeInCountries = setOf(Country.CAN, Country.GBR, Country.FRA),
        )

        val shippingDetails = build(
            brandToken,
            retailerUser(country = Country.USA),
            shipsToAddress = AddressFixtures.USA_ADDRESS,
        )!!

        assertUsImportDutiesSection(
            shippingDetails,
            madeInCountries = "Canada, France, and 1 more",
            shipsFromCountry = "Canada",
        )
    }

    @Test
    fun `can use various addresses to determine shipping country`() {
        val retailerUser = retailerUser(country = Country.USA)

        val shippingOriginBrandToken = seedBrand(
            shipsFrom = null,
            basedIn = Country.DEU,
            madeInCountries = setOf(Country.FRA),
        )
        publishDefaultShippingOrigin(shippingOriginBrandToken, Country.FRA)
        assertUsImportDutiesSection(
            build(
                shippingOriginBrandToken,
                retailerUser,
                shipsToAddress = AddressFixtures.USA_ADDRESS,
                basedIn = Country.DEU,
            )!!,
            madeInCountries = "France",
            shipsFromCountry = "France",
        )

        val basedInOnlyBrandToken = seedBrand(
            shipsFrom = null,
            basedIn = Country.DEU,
            madeInCountries = setOf(Country.FRA),
        )
        assertUsImportDutiesSection(
            build(
                basedInOnlyBrandToken,
                retailerUser,
                shipsToAddress = AddressFixtures.USA_ADDRESS,
                basedIn = Country.DEU,
            )!!,
            madeInCountries = "France",
            shipsFromCountry = "Germany",
        )

        val noCountryBrandToken = seedBrand(shipsFrom = null, basedIn = null, madeInCountries = setOf(Country.FRA))
        val generalSection = build(
            noCountryBrandToken,
            retailerUser,
            shipsToAddress = AddressFixtures.USA_ADDRESS,
        )!!.modal!!.sections.single()
        assertThat(generalSection.title!!.text).isEqualTo("Ships from United States.")
    }

    @Test
    fun `will get plain cta text for a ddp whitelisted brand shipping to the US`() {
        val brandToken = seedBrand(shipsFrom = Country.CAN)
        val retailerUser = retailerUser(country = Country.USA)
        seedDdpWhitelisted(brandToken)

        val shippingDetails = build(brandToken, retailerUser, shipsToAddress = AddressFixtures.USA_ADDRESS)!!

        assertThat(shippingDetails.ctaText).isEqualTo("Shipping details")
        assertThat(shippingDetails.modal!!.sections.last().title!!.text).isEqualTo("Delivered Duties Paid")
    }

    @Test
    fun `can get simple shipping details with insider duties`() {
        val brandToken = seedBrand(shipsFrom = Country.CAN)
        val retailerUser = retailerUser(country = Country.GBR)

        val shippingDetails = build(
            brandToken,
            retailerUser,
            shipsToAddress = AddressFixtures.UK_ADDRESS,
            insiderBrandBenefits = mapOf(
                brandToken to ApplicableMembershipBenefits(benefits = listOf(INSIDER_FREE_DUTIES)),
            ),
        )!!

        testAddressPathShippingDetails(
            shippingDetails,
            shippingInfoTextKey = "brand_view.shipping_details.modal.additional_fees",
        )
    }

    @Test
    fun `will get guaranteed free shipping details in modal`() {
        val brandToken = seedBrand(shipsFrom = Country.CAN)
        val retailerUser = retailerUser(country = Country.GBR)

        val freeShippingDisplayText = CondensedModalActionDisplayInfo(
            title = "Free shipping over £200",
            type = GUARANTEED_FREE_SHIPPING_THRESHOLD,
            promoModalDetails = PromoModalDetails(
                title = "Free shipping over £200",
                description = "Candle City is offering free shipping when you spend over £200.",
                details = listOf(),
            ),
            ctaText = null,
        )

        val shippingDetails = build(
            brandToken,
            retailerUser,
            shipsToAddress = AddressFixtures.UK_ADDRESS,
            freeShippingDisplayText = freeShippingDisplayText,
        )!!

        testAddressPathShippingDetails(
            shippingDetails,
            shippingInfoTextKey = "brand_view.shipping_details.modal.duties_message",
        )
        assertFreeShippingSection(
            freeShippingSection = shippingDetails.modal!!.sections[1],
            title = "Free shipping over £200",
            description = "Candle City is offering free shipping when you spend over £200.",
            isInsider = false,
        )
    }

    @Test
    fun `will get active insider free shipping with threshold and free duties in modal`() {
        assertInsiderFreeShippingModalSection(
            hasThreshold = true,
            hasFreeDuties = true,
            title = "Free shipping & duties over £100",
            description = "Spend over £100 with Candle City to unlock free shipping and import duties " +
                "with your Insider membership.",
        )
    }

    @Test
    fun `will get active insider free shipping with threshold only in modal`() {
        assertInsiderFreeShippingModalSection(
            hasThreshold = true,
            hasFreeDuties = false,
            title = "Free shipping over £100",
            description = "Spend over £100 with Candle City to unlock free shipping " +
                "with your Insider membership.",
        )
    }

    @Test
    fun `will get active insider free shipping with free duties only in modal`() {
        assertInsiderFreeShippingModalSection(
            hasThreshold = false,
            hasFreeDuties = true,
            title = "Free shipping & duties with Insider",
            description = "You get free shipping with Candle City and thousands more brands with your " +
                "Insider membership.",
        )
    }

    @Test
    fun `will get active insider with only free shipping in modal`() {
        assertInsiderFreeShippingModalSection(
            hasThreshold = false,
            hasFreeDuties = false,
            title = "Free shipping with Insider",
            description = "You get free shipping with Candle City and thousands more brands with your " +
                "Insider membership.",
        )
    }

    @Test
    fun `address path shipping details omit delivery estimate`() {
        val brandToken = seedBrand(shipsFrom = Country.CAN)
        val retailerUser = retailerUser(country = Country.CAN)

        val shippingDetails = build(
            brandToken,
            retailerUser,
            shipsToAddress = AddressFixtures.CANADA_ADDRESS_QUEBEC,
            lowerBoundLeadTimeDays = 1L,
            upperBoundLeadTimeDays = 5L,
        )!!

        assertNoDeliveryEstimate(shippingDetails)
        testAddressPathShippingDetails(shippingDetails, shippingInfoTextKey = null)
        assertThat(shippingDetails.modal!!.sections).hasSize(1)
    }

    @Test
    fun `address path keeps import duties section without delivery estimate`() {
        val brandToken = seedBrand(shipsFrom = Country.CAN)
        val retailerUser = retailerUser(country = Country.USA)

        val shippingDetails = build(
            brandToken,
            retailerUser,
            shipsToAddress = AddressFixtures.USA_ADDRESS,
            lowerBoundLeadTimeDays = 1L,
            upperBoundLeadTimeDays = 5L,
        )!!

        assertNoDeliveryEstimate(shippingDetails)
        assertThat(shippingDetails.modal!!.sections.first().title!!.text).isEqualTo("Import fees may apply")
    }

    @Test
    fun `header shipping details are correct without duties`() {
        val brandToken = seedBrand(shipsFrom = Country.CAN)
        val retailerUser = retailerUser(country = Country.CAN)
        givenOwnerDefaultShippingAddress(retailerUser, AddressFixtures.CANADA_ADDRESS_QUEBEC)

        val shippingDetails = buildHeader(brandToken, retailerUser)!!

        assertGeneralShippingInfo(shippingDetails, dateRange = "Jan 5-15", shippingInfoTextKey = null)
    }

    @Test
    fun `header shipping details are correct with duties`() {
        val brandToken = seedBrand(shipsFrom = Country.CAN)
        val retailerUser = retailerUser(country = Country.GBR)
        givenOwnerDefaultShippingAddress(retailerUser, AddressFixtures.UK_ADDRESS)

        val shippingDetails = buildHeader(brandToken, retailerUser)!!

        assertGeneralShippingInfo(
            shippingDetails,
            dateRange = "Jan 10-15",
            shippingInfoTextKey = "brand_view.shipping_details.modal.duties_message",
        )
    }

    @Test
    fun `header shipping details are correct when brand views own shop`() {
        val brandToken = seedBrand(shipsFrom = Country.CAN)
        val retailerUser = retailerUser(country = Country.USA)

        val shippingDetails = retailerUser.user.inSession {
            factory.build(
                brand = brand(brandToken),
                retailer = null,
                insiderBrandBenefits = mapOf(),
                freeShippingDisplayText = null,
                isForFbfBenefits = false,
            )
        }!!

        assertGeneralShippingInfo(shippingDetails, dateRange = "Jan 5-15", shippingInfoTextKey = null)
    }

    @Test
    fun `header shipping details are correct without duties in French`() {
        val brandToken = seedBrand(shipsFrom = Country.CAN)
        val retailerUser = retailerUser(country = Country.CAN, localeKey = LocaleKey.FRENCH)
        givenOwnerDefaultShippingAddress(retailerUser, AddressFixtures.CANADA_ADDRESS_QUEBEC)

        val shippingDetails = buildHeader(brandToken, retailerUser)!!

        assertGeneralShippingInfo(
            shippingDetails,
            dateRange = "5‑15 janv.",
            shippingInfoTextKey = null,
            localeKey = LocaleKey.FRENCH,
        )
    }

    @Test
    fun `header ships from the brand's default shipping origin`() {
        val brandToken = seedBrand(shipsFrom = Country.CAN)
        publishDefaultShippingOrigin(brandToken, Country.FRA)
        val retailerUser = retailerUser(country = Country.CAN)
        givenOwnerDefaultShippingAddress(retailerUser, AddressFixtures.CANADA_ADDRESS_QUEBEC)

        val shippingDetails = buildHeader(brandToken, retailerUser)!!

        assertThat(shippingDetails.modal!!.sections.first().bodyTexts[1].text).startsWith(shipsFromText("France"))
    }

    @Test
    fun `header producer keys the insider benefits by the brand token`() {
        val brandToken = seedBrand(shipsFrom = Country.CAN)
        val retailerUser = retailerUser(country = Country.GBR)
        givenOwnerDefaultShippingAddress(retailerUser, AddressFixtures.UK_ADDRESS)

        val withInsiderDuties = produceHeader(
            brandToken,
            retailerUser,
            applicableMembershipBenefits = ApplicableMembershipBenefits(benefits = listOf(INSIDER_FREE_DUTIES)),
        )!!
        val withoutBenefits = produceHeader(brandToken, retailerUser, applicableMembershipBenefits = null)!!

        assertGeneralShippingInfo(
            withInsiderDuties,
            dateRange = "Jan 10-15",
            shippingInfoTextKey = "brand_view.shipping_details.modal.additional_fees",
        )
        assertGeneralShippingInfo(
            withoutBenefits,
            dateRange = "Jan 10-15",
            shippingInfoTextKey = "brand_view.shipping_details.modal.duties_message",
        )
    }

    @Test
    fun `header producer passes the evergreen free shipping text through`() {
        val brandToken = seedBrand(shipsFrom = Country.CAN)
        val retailerUser = retailerUser(country = Country.GBR)
        givenOwnerDefaultShippingAddress(retailerUser, AddressFixtures.UK_ADDRESS)
        val freeShippingDisplayText = CondensedModalActionDisplayInfo(
            title = "Free shipping over £200",
            type = GUARANTEED_FREE_SHIPPING_THRESHOLD,
            promoModalDetails = PromoModalDetails(
                title = "Free shipping over £200",
                description = "Candle City is offering free shipping when you spend over £200.",
                details = listOf(),
            ),
            ctaText = null,
        )

        val shippingDetails = produceHeader(brandToken, retailerUser, evergreenFreeShippingDisplayInfo = freeShippingDisplayText)!!

        assertFreeShippingSection(
            freeShippingSection = shippingDetails.modal!!.sections[1],
            title = "Free shipping over £200",
            description = "Candle City is offering free shipping when you spend over £200.",
            isInsider = false,
        )
    }

    @Test
    fun `header producer needs both an eligible retailer and a faire source brand for faire source copy`() {
        clock.advance(30, TimeUnit.DAYS)
        val brandToken = seedBrand(shipsFrom = Country.CAN)
        val retailerUser = retailerUser(country = Country.USA)
        givenOwnerDefaultShippingAddress(retailerUser, AddressFixtures.USA_ADDRESS)

        fun firstSectionTitle(brandIsFaireSource: Boolean, retailerIsEligible: Boolean): String {
            val status = if (brandIsFaireSource) FulfilledByFaireStatusType.ENROLLED_WITH_BENEFITS_US else null
            val shippingDetails = produceHeader(
                brandToken,
                retailerUser,
                isFaireSourceEligibleRetailer = retailerIsEligible,
                brand = brand(brandToken, lowerBoundLeadTimeDays = 1L, upperBoundLeadTimeDays = 3L)
                    .copy(fulfilledByFaireStatus = status),
            )!!
            return shippingDetails.modal!!.sections.first().title!!.text!!
        }

        assertThat(firstSectionTitle(brandIsFaireSource = true, retailerIsEligible = true))
            .isEqualTo("Delivers by Feb 1-10 with Faire Source")
        assertThat(firstSectionTitle(brandIsFaireSource = true, retailerIsEligible = false))
            .doesNotContain("Faire Source")
        assertThat(firstSectionTitle(brandIsFaireSource = false, retailerIsEligible = true))
            .doesNotContain("Faire Source")
    }

    private fun seedBrand(
        shipsFrom: Country?,
        basedIn: Country? = shipsFrom,
        madeInCountries: Set<Country> = setOf(),
    ): Token<BRAND> {
        val brandEvent = testSetupHelper.createBrand(
            name = "Candle City",
            basedInState = null,
            basedInCountry = basedIn,
            shipsFromState = null,
            shipsFromCountry = shipsFrom,
            initialProductCount = 0,
        )
        for (country in madeInCountries) {
            testSetupHelper.createProductForBrand(brandEvent.token, madeInCountry = country)
        }
        if (madeInCountries.isNotEmpty()) {
            testSetupHelper.updateBrand(brandEvent.token) { it.copy(lastProductAddedAt = clock.currentDateTime()) }
        }
        return brandEvent.token
    }

    private fun retailerUser(country: Country, localeKey: LocaleKey = LocaleKey.ENGLISH): TestRetailer {
        val user = retailerUserTesterFactory.create(country = country, state = null)
        user.localeKey = localeKey
        return TestRetailer(user, country)
    }

    private fun givenOwnerDefaultShippingAddress(retailerUser: TestRetailer, address: Address) {
        val addressEvent = testSetupHelper.createAddress(
            country = Country.from(address.country)!!,
            postalCode = address.postalCode!!,
            city = address.city,
            stateOrProvince = address.stateOrProvince,
            latitude = address.latitude,
            longitude = address.longitude,
        )
        testSetupHelper.createUser(
            retailerToken = retailerUser.token,
            userToken = retailerUser.user.userToken,
            defaultShippingAddressToken = addressEvent.token,
        )
    }

    private class TestRetailer(val user: RetailerUserTester, country: Country) {
        val token: Token<RETAILER> = user.token
        val proto = Retailer(token = token.id, country = country.iso3166alpha3.name)
    }

    private fun seedDdpWhitelisted(brandToken: Token<BRAND>) {
        eventBus.simulatePublish(
            BrandShippingPreferenceEvent(brandToken = brandToken, version = 0L, ddpWhitelisted = true),
        )
    }

    private fun publishDefaultShippingOrigin(brandToken: Token<BRAND>, shipFromCountry: Country) {
        eventBus.simulatePublish(
            BrandShippingOriginEvent(
                token = Token.generate(),
                version = 0,
                brandToken = brandToken,
                isDefault = true,
                managedByEnum = ShippingOriginManagedBy.BRAND,
                shipFromCountry = shipFromCountry,
                createdAt = clock.currentDateTime(),
            ),
        )
    }

    private fun brand(
        brandToken: Token<BRAND>,
        shipsFromAddress: Address = AddressFixtures.CANADA_ADDRESS_ONTARIO,
        basedIn: Country = Country.fromIsoCode(shipsFromAddress.country)!!,
        lowerBoundLeadTimeDays: Long = 2L,
        upperBoundLeadTimeDays: Long = 5L,
        madeIn: Country? = null,
    ): Brand {
        return Brand(
            token = brandToken.id,
            name = "Candle City",
            lowerBoundLeadTimeDays = lowerBoundLeadTimeDays,
            upperBoundLeadTimeDays = upperBoundLeadTimeDays,
            shipsFromAddress = shipsFromAddress,
            shipsFromCountry = shipsFromAddress.country,
            shipsFrom = shipsFromAddress.country,
            basedIn = basedIn.name,
            madeIn = madeIn?.name,
        )
    }

    private fun produceHeader(
        brandToken: Token<BRAND>,
        retailerUser: TestRetailer,
        evergreenFreeShippingDisplayInfo: PromoDisplayInfo? = null,
        applicableMembershipBenefits: ApplicableMembershipBenefits? = null,
        isFaireSourceEligibleRetailer: Boolean = false,
        brand: Brand = brand(brandToken),
    ): ShippingDetails? {
        return retailerUser.user.inSession {
            headerShippingDetailsProducer.produce(
                brand = brand,
                retailer = retailerUser.proto,
                evergreenFreeShippingDisplayInfo = evergreenFreeShippingDisplayInfo,
                applicableMembershipBenefits = applicableMembershipBenefits,
                isFaireSourceEligibleRetailer = isFaireSourceEligibleRetailer,
            )
        }
    }

    private fun buildHeader(brandToken: Token<BRAND>, retailerUser: TestRetailer): ShippingDetails? {
        return retailerUser.user.inSession {
            factory.build(
                brand = brand(brandToken),
                retailer = retailerUser.proto,
                insiderBrandBenefits = mapOf(),
                freeShippingDisplayText = null,
                isForFbfBenefits = false,
            )
        }
    }

    private fun build(
        brandToken: Token<BRAND>,
        retailerUser: TestRetailer?,
        shipsToAddress: Address?,
        shipsFromAddress: Address = AddressFixtures.CANADA_ADDRESS_ONTARIO,
        basedIn: Country = Country.fromIsoCode(shipsFromAddress.country)!!,
        insiderBrandBenefits: Map<Token<BRAND>, ApplicableMembershipBenefits> = mapOf(),
        freeShippingDisplayText: PromoDisplayInfo? = null,
        lowerBoundLeadTimeDays: Long = 2L,
        upperBoundLeadTimeDays: Long = 5L,
        madeIn: Country? = null,
    ): ShippingDetails? {
        if (retailerUser != null && shipsToAddress != null) {
            assertThat(shipsToAddress.country).isEqualTo(retailerUser.proto.country)
        }

        val sessionUser = retailerUser ?: retailerUser(country = Country.USA)
        return sessionUser.user.inSession {
            factory.buildForAddress(
                brand = brand(
                    brandToken,
                    shipsFromAddress,
                    basedIn,
                    lowerBoundLeadTimeDays,
                    upperBoundLeadTimeDays,
                    madeIn,
                ),
                retailer = retailerUser?.proto,
                insiderBrandBenefits = insiderBrandBenefits,
                freeShippingDisplayText = freeShippingDisplayText,
            )
        }
    }

    private fun shipsFromText(shipsFromCountry: String): String {
        return "Ships from $shipsFromCountry."
    }

    private fun assertGeneralShippingInfo(
        shippingDetails: ShippingDetails,
        dateRange: String,
        shippingInfoTextKey: String?,
        localeKey: LocaleKey = LocaleKey.ENGLISH,
    ) {
        assertThat(shippingDetails.text).isEqualTo(
            stringTranslator.get(localeKey, "brand_view.get_it_by.unbolded", dateRange),
        )
        assertThat(shippingDetails.ctaText).isEqualTo(
            stringTranslator.get(localeKey, "brand_view.shipping_details.cta_text"),
        )

        val modal = shippingDetails.modal!!
        assertThat(modal.title).isEqualTo(stringTranslator.get(localeKey, "brand_view.shipping_details.modal.title"))

        with(modal.icon!!) {
            assertThat(type).isEqualTo(FaireIcon.Type.SHIPPING)
            assertThat(colorToken).isEqualTo(ColorTokenKey.ACTION_ICON_DEFAULT)
            assertThat(backgroundColorToken).isEqualTo(ColorTokenKey.ACTION_SURFACE_SUBDUED)
        }

        with(modal.sections.first()) {
            assertThat(title!!.style!!.type).isEqualTo(TextStyleType.PARAGRAPH)
            assertThat(title!!.style!!.decorators).containsExactly(TextDecorator.EMPHASIS)
            assertThat(title!!.text).isEqualTo(stringTranslator.get(localeKey, "brand_view.delivers_by", dateRange))

            assertThat(bodyTexts).hasSize(2)
            assertThat(bodyTexts).allSatisfy { text ->
                assertThat(text.style!!.type).isEqualTo(TextStyleType.PARAGRAPH)
                assertThat(text.style!!.decorators).isEmpty()
                assertThat(text.style!!.maxLines).isEqualTo(100)
            }

            assertThat(bodyTexts[0].text).isEqualTo(stringTranslator.get(localeKey, "brand_view.delivers_by.details"))

            val countryText = stringTranslator.get(
                localeKey,
                "brand_view.shipping_details.modal.ships_from",
                mapOf("shipsFromCountry" to "Canada"),
            )
            val shippingInfoText = shippingInfoTextKey?.let { stringTranslator.get(localeKey, it) } ?: ""
            assertThat(bodyTexts[1].text).isEqualTo("$countryText $shippingInfoText".trim())
        }
    }

    private fun assertNoDeliveryEstimate(shippingDetails: ShippingDetails) {
        assertThat(shippingDetails.text).isNull()
        assertThat(shippingDetails.modal!!.sections).allSatisfy { section ->
            assertThat(section.title?.text).doesNotContain("Delivers by")
            assertThat(section.title?.text).doesNotContain("Get it by")
            assertThat(section.bodyTexts).allSatisfy { bodyText ->
                assertThat(bodyText.text).doesNotContain("Get it by")
                assertThat(bodyText.text).doesNotContain("days or less")
            }
        }
    }

    private fun testAddressPathShippingDetails(
        shippingDetails: ShippingDetails,
        shippingInfoTextKey: String?,
        shipsFromCountry: String = "Canada",
    ) {
        val localeKey = LocaleKey.ENGLISH
        assertThat(shippingDetails.text).isNull()
        assertThat(shippingDetails.ctaText).isEqualTo(
            stringTranslator.get(localeKey, "brand_view.shipping_details.cta_text"),
        )

        val modal = shippingDetails.modal!!
        assertThat(modal.title).isEqualTo(stringTranslator.get(localeKey, "brand_view.shipping_details.modal.title"))

        with(modal.icon!!) {
            assertThat(type).isEqualTo(FaireIcon.Type.SHIPPING)
            assertThat(colorToken).isEqualTo(ColorTokenKey.ACTION_ICON_DEFAULT)
            assertThat(backgroundColorToken).isEqualTo(ColorTokenKey.ACTION_SURFACE_SUBDUED)
        }

        with(modal.sections.first()) {
            assertThat(title!!.style!!.type).isEqualTo(TextStyleType.PARAGRAPH)
            assertThat(title!!.style!!.decorators).containsExactly(TextDecorator.EMPHASIS)
            assertThat(title!!.text).isEqualTo(shipsFromText(shipsFromCountry))

            if (shippingInfoTextKey == null) {
                assertThat(bodyTexts).isEmpty()
            } else {
                assertThat(bodyTexts.single().text).isEqualTo(stringTranslator.get(localeKey, shippingInfoTextKey))
            }
        }
    }

    private fun assertUsImportDutiesSection(
        shippingDetails: ShippingDetails,
        madeInCountries: String,
        shipsFromCountry: String,
    ) {
        assertThat(shippingDetails.text).isNull()
        assertThat(shippingDetails.ctaText).isEqualTo("Shipping & duties")

        with(shippingDetails.modal!!.sections.first()) {
            assertThat(title!!.text).isEqualTo("Import fees may apply")
            assertThat(bodyTexts.single().text).isEqualTo(
                "This brand sells products from $madeInCountries, and ships from $shipsFromCountry. " +
                    "Import duties are assessed based on the made in location of each product.",
            )
            assertThat(ctaText).isEqualTo("Learn more")
            assertThat(ctaLink).isEqualTo(
                urlFactoryBuilderProvider.get()
                    .build(viewOnTheWeb = true)
                    .supportArticle(
                        article = SupportArticle.TARIFF_UPDATES_RETAILER_IMPACTS_2025,
                        section = DE_MINIMIS_IMPACT_SECTION,
                    )
                    .toString(),
            )
        }
    }

    private fun assertFreeShippingSection(
        freeShippingSection: ShippingDetailsModalSection,
        title: String,
        description: String,
        isInsider: Boolean,
    ) {
        with(freeShippingSection.title!!) {
            assertThat(style!!.type).isEqualTo(TextStyleType.PARAGRAPH)
            assertThat(style!!.decorators).containsExactly(TextDecorator.EMPHASIS)

            if (isInsider) {
                assertThat(style!!.color).isEqualTo(ColorTokenKey.DECORATIVE_SHADE_60)
                assertThat(prefixImageOrIconElement!!.icon!!.type).isEqualTo(FaireIcon.Type.INSIDER_KEY)
                assertThat(prefixImageOrIconElement!!.icon!!.colorToken).isEqualTo(ColorTokenKey.DECORATIVE_ICON_60)
            } else {
                assertThat(style!!.color).isNull()
                assertThat(prefixImageOrIconElement).isNull()
            }

            assertThat(text).isEqualTo(title)
        }

        with(freeShippingSection.bodyTexts.single()) {
            assertThat(style!!.type).isEqualTo(TextStyleType.PARAGRAPH)
            assertThat(style!!.decorators).isEmpty()
            assertThat(style!!.maxLines).isEqualTo(100)
            assertThat(text).isEqualTo(description)
        }
    }

    private fun assertInsiderFreeShippingModalSection(
        hasThreshold: Boolean,
        hasFreeDuties: Boolean,
        title: String,
        description: String,
    ) {
        val brandToken = seedBrand(shipsFrom = Country.CAN)
        val retailerUser = retailerUser(country = Country.GBR)

        val benefits = when {
            hasThreshold && hasFreeDuties -> listOf(INSIDER_FREE_SHIPPING_WITH_THRESHOLD, INSIDER_FREE_DUTIES_WITH_THRESHOLD)
            hasThreshold -> listOf(INSIDER_FREE_SHIPPING_WITH_THRESHOLD)
            hasFreeDuties -> listOf(INSIDER_FREE_SHIPPING, INSIDER_FREE_DUTIES)
            else -> listOf(INSIDER_FREE_SHIPPING)
        }

        val freeShippingDisplayText = CondensedModalActionDisplayInfo(
            title = title,
            type = INSIDER_UPSELL_LABEL,
            promoModalDetails = PromoModalDetails(
                title = title,
                description = description,
                details = listOf(),
            ),
            ctaText = null,
        )

        val shippingDetails = build(
            brandToken,
            retailerUser,
            shipsToAddress = AddressFixtures.UK_ADDRESS,
            insiderBrandBenefits = mapOf(brandToken to ApplicableMembershipBenefits(benefits = benefits)),
            freeShippingDisplayText = freeShippingDisplayText,
        )!!

        testAddressPathShippingDetails(
            shippingDetails,
            shippingInfoTextKey = if (hasFreeDuties) {
                "brand_view.shipping_details.modal.additional_fees"
            } else {
                "brand_view.shipping_details.modal.duties_message"
            },
        )
        assertFreeShippingSection(
            freeShippingSection = shippingDetails.modal!!.sections[1],
            title = title,
            description = description,
            isInsider = true,
        )
    }
}
