package com.faire.brand

import com.faire.address.AddressFixtures
import com.faire.address.Country
import com.faire.brand.BrandPageShippingDetailsBuilder.Companion.DE_MINIMIS_IMPACT_SECTION
import com.faire.brand.promos.CondensedModalActionDisplayInfo
import com.faire.brand.promos.CondensedModalActionDisplayInfo.PromoModalDetails
import com.faire.brand.promos.CondensedNoActionDisplayInfo
import com.faire.brand.promos.PromoDisplayInfo
import com.faire.brand.seams.BrandPageMadeInCountriesFetcher
import com.faire.common.SupportArticle
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.common.UrlFactoryTestFixture
import com.faire.core.localization.FakeEnglishStringTranslator
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.Brand
import com.faire.proto.data.FaireIcon
import com.faire.proto.data.PromoDisplayText.PromoType
import com.faire.proto.data.PromoDisplayText.PromoType.GUARANTEED_FREE_SHIPPING_THRESHOLD
import com.faire.proto.data.PromoDisplayText.PromoType.INSIDER_UPSELL_LABEL
import com.faire.proto.data.Retailer
import com.faire.proto.data.ShippingDetails
import com.faire.proto.data.SlateTextStyle.TextDecorator
import com.faire.settings.FulfilledByFaireSetting.FAIRE_SOURCE_LEAD_TIME_UPPER_BOUND_DAYS
import com.faire.settings.Settings
import com.faire.shipments.CoreShipmentSetting.ENABLE_SHIPS_FROM_SHIPPING_DETAILS_COPY_260826
import com.faire.shipments.ShippingTimeRangeEstimator
import com.faire.shipments.data.ShippingCostAddressData
import com.faire.shipments.ddp.DdpBrandEligibilityChecker
import io.mockk.every
import io.mockk.mockk
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BRAND_PAGE)
internal class BrandPageShippingDetailsBuilderTest {
    private val stringTranslator = FakeEnglishStringTranslator()
    private val settings = mockk<Settings>(relaxed = true)
    private val shippingTimeRangeEstimator = mockk<ShippingTimeRangeEstimator>()
    private val brandPageMadeInCountriesFetcher = mockk<BrandPageMadeInCountriesFetcher>()
    private val ddpBrandEligibilityChecker = mockk<DdpBrandEligibilityChecker>()

    private val urlFactoryBuilderProvider = UrlFactoryTestFixture.createUrlFactoryBuilderProvider(
        baseUrl = "https://www.faire.com".toHttpUrl(),
        settings = settings,
    )

    private val builder = BrandPageShippingDetailsBuilder(
        stringTranslator = stringTranslator,
        urlFactoryBuilderProvider = urlFactoryBuilderProvider,
        shippingTimeRangeEstimator = shippingTimeRangeEstimator,
        brandPageMadeInCountriesFetcher = brandPageMadeInCountriesFetcher,
        ddpBrandEligibilityChecker = ddpBrandEligibilityChecker,
        settings = settings,
    )

    private val brandToken = Token.generate<BRAND>()
    private val retailerToken = Token.generate<RETAILER>()
    private val brand = brand()
    private val retailer = Retailer(token = retailerToken.id, country = Country.GBR.iso3166alpha3.name)
    private val shipsToAddress = ShippingCostAddressData.fromAddress(AddressFixtures.UK_ADDRESS)
    private val deliveryWindowCalls = mutableListOf<DeliveryWindowCall>()

    @BeforeEach
    fun setUp() {
        every { settings.get(ENABLE_SHIPS_FROM_SHIPPING_DETAILS_COPY_260826) } returns true
        stubDeliveryWindow("Jan 5-15")
    }

    @Test
    fun `returns null when there is no delivery window`() {
        stubDeliveryWindow(null)

        assertThat(build()).isNull()
    }

    @Test
    fun `passes the brand's resolved ships-from address, the ship-to address and the retailer token to the estimator`() {
        build()

        val expected = DeliveryWindowCall(
            lowerBoundLeadTimeDays = 2L,
            upperBoundLeadTimeDays = 5L,
            leadTimeDays = null,
            shipsFrom = ShippingCostAddressData.fromAddress(AddressFixtures.CANADA_ADDRESS_ONTARIO),
            shipsTo = shipsToAddress,
            retailerToken = retailerToken,
        )
        assertThat(deliveryWindowCalls).isNotEmpty().allSatisfy { call ->
            assertThat(call).isEqualTo(expected)
        }
    }

    @Test
    fun `passes a null ship-to address and retailer token when there is no retailer`() {
        build(retailer = null, shipsToAddress = null)

        assertThat(deliveryWindowCalls).isNotEmpty().allSatisfy { call ->
            assertThat(call.shipsTo).isNull()
            assertThat(call.retailerToken).isNull()
        }
    }

    @Test
    fun `builds the get-it-by text, cta and a single general section when no duties apply`() {
        val shippingDetails = build(shipmentDutiesStatus = ShippingDetailsDutiesStatus.NO_DUTIES)!!

        assertThat(shippingDetails.text).isEqualTo("Get it by Jan 5-15")
        assertThat(shippingDetails.ctaText).isEqualTo(stringTranslator.get("brand_view.shipping_details.cta_text"))
        assertThat(shippingDetails.modal!!.title).isEqualTo(
            stringTranslator.get("brand_view.shipping_details.modal.title"),
        )
        assertThat(shippingDetails.modal!!.icon!!.type).isEqualTo(FaireIcon.Type.SHIPPING)

        val section = shippingDetails.modal!!.sections.single()
        assertThat(section.title!!.text).isEqualTo("Delivers by Jan 5-15")
        assertThat(section.title!!.style!!.decorators).containsExactly(TextDecorator.EMPHASIS)
        assertThat(section.bodyTexts.map { it.text }).containsExactly(
            stringTranslator.get("brand_view.delivers_by.details"),
            "Ships from Canada.",
        )
        assertThat(section.bodyTexts).allSatisfy { assertThat(it.style!!.maxLines).isEqualTo(100) }
    }

    @Test
    fun `does not consult the ddp checker or the made-in fetcher when no duties apply`() {
        // Neither collaborator is stubbed, so any call to them fails the test.
        assertThat(build(shipmentDutiesStatus = ShippingDetailsDutiesStatus.NO_DUTIES)).isNotNull()
    }

    @Test
    fun `uses the legacy shipping country copy when the ships-from copy setting is off`() {
        every { settings.get(ENABLE_SHIPS_FROM_SHIPPING_DETAILS_COPY_260826) } returns false

        val section = build()!!.modal!!.sections.single()

        assertThat(section.bodyTexts.last().text).isEqualTo("Shipping country: Canada.")
    }

    @Test
    fun `appends the duties message for plain duties`() {
        stubDdpWhitelisted(false)

        val section = build(shipmentDutiesStatus = ShippingDetailsDutiesStatus.DUTIES)!!.modal!!.sections.single()

        assertThat(section.bodyTexts.last().text).isEqualTo(
            "Ships from Canada. " + stringTranslator.get("brand_view.shipping_details.modal.duties_message"),
        )
    }

    @Test
    fun `appends the additional fees message for insider-eligible duties`() {
        stubDdpWhitelisted(false)

        val section = build(
            shipmentDutiesStatus = ShippingDetailsDutiesStatus.INSIDER_ELIGIBLE_DUTIES,
        )!!.modal!!.sections.single()

        assertThat(section.bodyTexts.last().text).isEqualTo(
            "Ships from Canada. " + stringTranslator.get("brand_view.shipping_details.modal.additional_fees"),
        )
    }

    @Test
    fun `adds no nested duties message for usmca duties`() {
        stubDdpWhitelisted(false)

        val shippingDetails = build(shipmentDutiesStatus = ShippingDetailsDutiesStatus.USMCA_DUTIES)!!

        assertThat(shippingDetails.modal!!.sections).hasSize(1)
        assertThat(shippingDetails.modal!!.sections.single().bodyTexts.last().text).isEqualTo("Ships from Canada.")
    }

    @Test
    fun `adds the ddp section and drops the nested duties message when the brand is whitelisted and duties apply`() {
        stubDdpWhitelisted(true)

        val shippingDetails = build(shipmentDutiesStatus = ShippingDetailsDutiesStatus.DUTIES)!!

        val sections = shippingDetails.modal!!.sections
        assertThat(sections).hasSize(2)
        assertThat(sections[0].bodyTexts.last().text).isEqualTo("Ships from Canada.")
        assertThat(sections[1].title!!.text).isEqualTo(
            stringTranslator.get("brand_view.shipping_details.modal.ddp_whitelisted.title"),
        )
        assertThat(sections[1].bodyTexts.single().text).isEqualTo(
            stringTranslator.get("brand_view.shipping_details.modal.ddp_whitelisted.subtext"),
        )
        assertThat(shippingDetails.ctaText).isEqualTo(stringTranslator.get("brand_view.shipping_details.cta_text"))
    }

    @Test
    fun `does not add the ddp section when the brand is whitelisted but no duties apply`() {
        stubDdpWhitelisted(true)

        val shippingDetails = build(shipmentDutiesStatus = ShippingDetailsDutiesStatus.NO_DUTIES)!!

        assertThat(shippingDetails.modal!!.sections).hasSize(1)
    }

    @Test
    fun `adds the distinct import duties section and cta for usa duties when the brand is not whitelisted`() {
        stubDdpWhitelisted(false)
        every { brandPageMadeInCountriesFetcher.getMadeInCountriesForBrand(brandToken) } returns setOf(Country.GBR)

        val shippingDetails = build(shipmentDutiesStatus = ShippingDetailsDutiesStatus.USA_DUTIES)!!

        assertThat(shippingDetails.ctaText).isEqualTo(
            stringTranslator.get("brand_view.shipping_details.distinct_duties.cta_text"),
        )
        val sections = shippingDetails.modal!!.sections
        assertThat(sections).hasSize(2)
        assertThat(sections[0].bodyTexts.map { it.text }).containsExactly(
            stringTranslator.get("brand_view.delivers_by.details"),
        )
        with(sections[1]) {
            assertThat(title!!.text).isEqualTo(
                stringTranslator.get("brand_view.shipping_details.modal.distinct_import_duties.title.v2"),
            )
            assertThat(bodyTexts.single().text).isEqualTo(
                stringTranslator.get(
                    "brand_view.us_import_duties.ships_from_and_made_in",
                    "United Kingdom",
                    "Canada",
                ),
            )
            assertThat(ctaText).isEqualTo(stringTranslator.get("brand_view.distinct_import_duties.cta_text"))
            assertThat(ctaLink).isEqualTo(
                urlFactoryBuilderProvider.get().build(viewOnTheWeb = true).supportArticle(
                    article = SupportArticle.TARIFF_UPDATES_RETAILER_IMPACTS_2025,
                    section = DE_MINIMIS_IMPACT_SECTION,
                ).toString(),
            )
        }
    }

    @Test
    fun `lists china first, then the rest alphabetically, collapsing everything after two countries`() {
        stubDdpWhitelisted(false)
        every { brandPageMadeInCountriesFetcher.getMadeInCountriesForBrand(brandToken) } returns
            setOf(Country.FRA, Country.CHN, Country.CAN, Country.DEU)

        val distinct = build(shipmentDutiesStatus = ShippingDetailsDutiesStatus.USA_DUTIES)!!.modal!!.sections[1]

        assertThat(distinct.bodyTexts.single().text).isEqualTo(
            stringTranslator.get(
                "brand_view.us_import_duties.ships_from_and_made_in",
                "China, Canada, and 2 more",
                "Canada",
            ),
        )
    }

    @Test
    fun `merges the brand's own made-in country into the catalog made-in countries without duplicating it`() {
        stubDdpWhitelisted(false)
        every { brandPageMadeInCountriesFetcher.getMadeInCountriesForBrand(brandToken) } returns setOf(Country.FRA)

        val distinct = build(
            brand = brand(madeIn = Country.FRA),
            shipmentDutiesStatus = ShippingDetailsDutiesStatus.USA_DUTIES,
        )!!.modal!!.sections[1]

        assertThat(distinct.bodyTexts.single().text).isEqualTo(
            stringTranslator.get("brand_view.us_import_duties.ships_from_and_made_in", "France", "Canada"),
        )
    }

    @Test
    fun `lists the brand's own made-in country alongside a different catalog made-in country`() {
        stubDdpWhitelisted(false)
        every { brandPageMadeInCountriesFetcher.getMadeInCountriesForBrand(brandToken) } returns setOf(Country.CAN)

        val distinct = build(
            brand = brand(madeIn = Country.FRA),
            shipmentDutiesStatus = ShippingDetailsDutiesStatus.USA_DUTIES,
        )!!.modal!!.sections[1]

        assertThat(distinct.bodyTexts.single().text).isEqualTo(
            stringTranslator.get(
                "brand_view.us_import_duties.ships_from_and_made_in",
                stringTranslator.concatenateListWithAnd(listOf("Canada", "France")),
                "Canada",
            ),
        )
    }

    @Test
    fun `falls back to the ships-from-only message when there are no made-in countries`() {
        stubDdpWhitelisted(false)
        every { brandPageMadeInCountriesFetcher.getMadeInCountriesForBrand(brandToken) } returns setOf()

        val distinct = build(shipmentDutiesStatus = ShippingDetailsDutiesStatus.USA_DUTIES)!!.modal!!.sections[1]

        assertThat(distinct.bodyTexts.single().text).isEqualTo(
            stringTranslator.get("brand_view.us_import_duties.ships_from_only", "Canada"),
        )
    }

    @Test
    fun `skips the distinct import duties section and the made-in lookup when the brand is whitelisted`() {
        stubDdpWhitelisted(true)

        val shippingDetails = build(shipmentDutiesStatus = ShippingDetailsDutiesStatus.USA_DUTIES)!!

        assertThat(shippingDetails.ctaText).isEqualTo(stringTranslator.get("brand_view.shipping_details.cta_text"))
        assertThat(shippingDetails.modal!!.sections).hasSize(2)
        assertThat(shippingDetails.modal!!.sections[1].title!!.text).isEqualTo(
            stringTranslator.get("brand_view.shipping_details.modal.ddp_whitelisted.title"),
        )
    }

    @Test
    fun `uses the faire source copy and the brand's upper bound lead time for fbf benefits`() {
        val section = build(isForFbfBenefits = true)!!.modal!!.sections.single()

        assertThat(section.title!!.text).isEqualTo("Delivers by Jan 5-15 with Faire Source")
        assertThat(section.bodyTexts.single().text).isEqualTo(
            stringTranslator.get("brand_view.faire_source.delivers_by.details", 5L),
        )
        assertThat(section.ctaText).isEqualTo(
            stringTranslator.get("brand_view.faire_source.delivers_by.details.learn_more"),
        )
        assertThat(section.ctaLink).isEqualTo(
            urlFactoryBuilderProvider.get().build(viewOnTheWeb = true).supportArticle(SupportArticle.FAIRE_SOURCE).toString(),
        )
    }

    @Test
    fun `falls back to the faire source lead time setting when the brand has no upper bound`() {
        every { settings.get(FAIRE_SOURCE_LEAD_TIME_UPPER_BOUND_DAYS) } returns 7L

        val section = build(
            brand = brand().copy(upperBoundLeadTimeDays = null),
            isForFbfBenefits = true,
        )!!.modal!!.sections.single()

        assertThat(section.bodyTexts.single().text).isEqualTo(
            stringTranslator.get("brand_view.faire_source.delivers_by.details", 7L),
        )
    }

    @Test
    fun `adds a free shipping section with the insider key icon for an insider upsell`() {
        val section = build(
            freeShippingDisplayText = freeShippingInfo(title = "Insider free shipping", type = INSIDER_UPSELL_LABEL),
        )!!.modal!!.sections.last()

        assertThat(section.title!!.text).isEqualTo("Insider free shipping")
        assertThat(section.title!!.prefixImageOrIconElement!!.icon!!.type).isEqualTo(FaireIcon.Type.INSIDER_KEY)
        assertThat(section.bodyTexts.single().text).isEqualTo("Free shipping description")
    }

    @Test
    fun `adds a plain free shipping section for other promo types`() {
        val section = build(
            freeShippingDisplayText = freeShippingInfo(
                title = "Free shipping over £200",
                type = GUARANTEED_FREE_SHIPPING_THRESHOLD,
            ),
        )!!.modal!!.sections.last()

        assertThat(section.title!!.text).isEqualTo("Free shipping over £200")
        assertThat(section.title!!.prefixImageOrIconElement).isNull()
        assertThat(section.title!!.style!!.decorators).containsExactly(TextDecorator.EMPHASIS)
    }

    @Test
    fun `omits the free shipping section when the promo has no modal description`() {
        val noModal = CondensedNoActionDisplayInfo(
            title = "Free shipping",
            type = GUARANTEED_FREE_SHIPPING_THRESHOLD,
            icon = FaireIcon(type = FaireIcon.Type.SHIPPING),
        )

        assertThat(build(freeShippingDisplayText = noModal)!!.modal!!.sections).hasSize(1)
    }

    @Test
    fun `builds a ships-from-only section with no text or delivery window when the estimate is excluded`() {
        val shippingDetails = build(
            shipmentDutiesStatus = ShippingDetailsDutiesStatus.NO_DUTIES,
            includeDeliveryEstimate = false,
        )!!

        assertThat(shippingDetails.text).isNull()
        assertThat(deliveryWindowCalls).isEmpty()
        assertThat(shippingDetails.ctaText).isEqualTo(stringTranslator.get("brand_view.shipping_details.cta_text"))
        val section = shippingDetails.modal!!.sections.single()
        assertThat(section.title!!.text).isEqualTo("Ships from Canada.")
        assertThat(section.title!!.style!!.decorators).containsExactly(TextDecorator.EMPHASIS)
        assertThat(section.bodyTexts).isEmpty()
    }

    @Test
    fun `adds the duties message as the ships-from body when the estimate is excluded and duties apply`() {
        stubDdpWhitelisted(false)

        val shippingDetails = build(
            shipmentDutiesStatus = ShippingDetailsDutiesStatus.DUTIES,
            includeDeliveryEstimate = false,
        )!!

        assertThat(shippingDetails.text).isNull()
        assertThat(deliveryWindowCalls).isEmpty()
        val section = shippingDetails.modal!!.sections.single()
        assertThat(section.title!!.text).isEqualTo("Ships from Canada.")
        assertThat(section.bodyTexts.single().text).isEqualTo(
            stringTranslator.get("brand_view.shipping_details.modal.duties_message"),
        )
    }

    @Test
    fun `omits the ships-from section for usa duties when the estimate is excluded`() {
        stubDdpWhitelisted(false)
        every { brandPageMadeInCountriesFetcher.getMadeInCountriesForBrand(brandToken) } returns setOf(Country.GBR)

        val shippingDetails = build(
            shipmentDutiesStatus = ShippingDetailsDutiesStatus.USA_DUTIES,
            includeDeliveryEstimate = false,
        )!!

        assertThat(shippingDetails.text).isNull()
        assertThat(deliveryWindowCalls).isEmpty()
        assertThat(shippingDetails.ctaText).isEqualTo(
            stringTranslator.get("brand_view.shipping_details.distinct_duties.cta_text"),
        )
        assertThat(shippingDetails.modal!!.sections.single().title!!.text).isEqualTo(
            stringTranslator.get("brand_view.shipping_details.modal.distinct_import_duties.title.v2"),
        )
    }

    private fun stubDdpWhitelisted(whitelisted: Boolean) {
        every { ddpBrandEligibilityChecker.isDdpWhitelisted(brandToken) } returns whitelisted
    }

    private fun stubDeliveryWindow(window: String?) {
        deliveryWindowCalls.clear()
        every {
            shippingTimeRangeEstimator.getDeliveryWindow(
                lowerBoundLeadTimeDays = any(),
                upperBoundLeadTimeDays = any(),
                leadTimeDays = any(),
                shipsFrom = any(),
                shipsTo = any(),
                retailerToken = any(),
            )
        } answers {
            deliveryWindowCalls += DeliveryWindowCall(
                lowerBoundLeadTimeDays = firstArg(),
                upperBoundLeadTimeDays = secondArg(),
                leadTimeDays = thirdArg(),
                shipsFrom = arg(3),
                shipsTo = arg(4),
                retailerToken = arg(5),
            )
            window
        }
    }

    private data class DeliveryWindowCall(
        val lowerBoundLeadTimeDays: Long?,
        val upperBoundLeadTimeDays: Long?,
        val leadTimeDays: Long?,
        val shipsFrom: ShippingCostAddressData?,
        val shipsTo: ShippingCostAddressData?,
        val retailerToken: Token<RETAILER>?,
    )

    private fun freeShippingInfo(title: String, type: PromoType): CondensedModalActionDisplayInfo =
        CondensedModalActionDisplayInfo(
            title = title,
            type = type,
            promoModalDetails = PromoModalDetails(
                title = title,
                description = "Free shipping description",
                details = listOf(),
            ),
            ctaText = null,
        )

    private fun brand(madeIn: Country? = null): Brand = Brand(
        token = brandToken.id,
        name = "Candle City",
        lowerBoundLeadTimeDays = 2L,
        upperBoundLeadTimeDays = 5L,
        shipsFromAddress = AddressFixtures.CANADA_ADDRESS_ONTARIO,
        madeIn = madeIn?.name,
    )

    private fun build(
        brand: Brand = this.brand,
        retailer: Retailer? = this.retailer,
        shipsToAddress: ShippingCostAddressData? = this.shipsToAddress,
        shipsFromCountry: Country = Country.CAN,
        shipmentDutiesStatus: ShippingDetailsDutiesStatus = ShippingDetailsDutiesStatus.NO_DUTIES,
        freeShippingDisplayText: PromoDisplayInfo? = null,
        isForFbfBenefits: Boolean = false,
        includeDeliveryEstimate: Boolean = true,
    ): ShippingDetails? {
        return builder.build(
            brand = brand,
            retailer = retailer,
            shipsToAddress = shipsToAddress,
            shipsFromCountry = shipsFromCountry,
            shipmentDutiesStatus = shipmentDutiesStatus,
            freeShippingDisplayText = freeShippingDisplayText,
            isForFbfBenefits = isForFbfBenefits,
            includeDeliveryEstimate = includeDeliveryEstimate,
        )
    }
}
