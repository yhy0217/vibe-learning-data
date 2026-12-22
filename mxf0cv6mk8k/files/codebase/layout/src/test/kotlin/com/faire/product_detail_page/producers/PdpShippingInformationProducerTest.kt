package com.faire.product_detail_page.producers

import com.faire.address.Country
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.common.UrlFactory
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.core.session.RetailerSessionData
import com.faire.core.time.Clock
import com.faire.direct.FaireDirectBenefitsFetcher
import com.faire.layout.settings.DarkReadAwareSettings
import com.faire.layout.shipments.LayoutImportShipmentInfoGenerator.LinkedShipsFromContext
import com.faire.layout.shipments.LayoutImportShipmentInfoGenerator.PlainShipsFromContext
import com.faire.layout.shipments.LayoutImportShipmentInfoGenerator.ProductPageShipsFromContext
import com.faire.layout.shipments.LayoutImportShipmentInfoGenerator.ShipmentDuties
import com.faire.localization.DateFormatter
import com.faire.localization.MoneyFormatter
import com.faire.localization.StringTranslator
import com.faire.pdp.PdpSetting.PDP_EXCLUSIVITY_SHIPPING_ROW_261022
import com.faire.pdp.ProductPageSetting.PDP_INFO_HIERARCHY_REDESIGN_ATF_260810
import com.faire.proto.data.Brand
import com.faire.proto.data.FaireIcon
import com.faire.proto.data.InformationMessage
import com.faire.proto.data.PdpShippingInformation
import com.faire.proto.data.Product
import com.faire.proto.data.Retailer
import com.faire.proto.data.UserTranslatedString
import com.faire.proto.layout.shared.RichTextDecorator
import com.faire.retailers.insider.CoreInsiderBrandLabelBuilder
import com.faire.settings.Settings
import com.faire.shipments.CoreShipmentSetting.ENHANCED_SHIPPING_ESTIMATE_UX_260505
import com.faire.shipments.CoreShipmentSetting.EXCLUDE_GFS_FROM_FREE_SHIPPING_DEDUP_261020
import com.faire.shipments.FreeShippingService
import com.faire.shipments.data.ShippingCostAddressData
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private val BRAND_TOKEN = Token.generate<BRAND>()
private val RETAILER_TOKEN = Token.generate<RETAILER>()
private val NOW = DateTime(2026, 8, 24, 12, 0)
private const val POSTAL_CODE = "94103"
private const val HELP_LINK = "https://faire.com/support/tariffs"
private const val ARG_SEPARATOR = "|"

/**
 * Covers the substitutions this port makes rather than the row rendering, which is carried over unchanged and is
 * exercised by the product-details-page component tests.
 *
 * [StringTranslator] echoes the key it is asked for joined with its format arguments, so assertions can distinguish
 * both the sentence variant and the values interpolated into it: the ships-to keys are used only when a destination
 * postal code resolved, and the made-in keys only when a made-in country is present. Echoing the arguments also keeps
 * the placeholders the producer positions ({linkLabel}, {postalCode}) in the rendered template, so the link and
 * postal-code buttons are actually produced.
 */
@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class PdpShippingInformationProducerTest {
    private val actionScopedRequestInformationProvider = mockk<ActionScopedOptional<RequestInformation>>()
    private val clock = mockk<Clock>()
    private val coreInsiderBrandLabelBuilder = mockk<CoreInsiderBrandLabelBuilder>(relaxed = true)
    private val darkReadAwareSettings = mockk<DarkReadAwareSettings>()
    private val dateFormatter = mockk<DateFormatter>(relaxed = true)
    private val faireDirectBenefitsFetcher = mockk<FaireDirectBenefitsFetcher>(relaxed = true)
    private val freeShippingService = mockk<FreeShippingService>(relaxed = true)
    private val moneyFormatter = mockk<MoneyFormatter>(relaxed = true)
    private val settings = mockk<Settings>(relaxed = true)
    private val stringTranslator = mockk<StringTranslator>()
    private val urlFactoryBuilderProvider = mockk<UrlFactory.Builder.Provider>(relaxed = true)

    private val producer = PdpShippingInformationProducer(
        actionScopedRequestInformationProvider = actionScopedRequestInformationProvider,
        clock = clock,
        coreInsiderBrandLabelBuilder = coreInsiderBrandLabelBuilder,
        darkReadAwareSettings = darkReadAwareSettings,
        dateFormatter = dateFormatter,
        faireDirectBenefitsFetcher = faireDirectBenefitsFetcher,
        freeShippingService = freeShippingService,
        moneyFormatter = moneyFormatter,
        settings = settings,
        stringTranslator = stringTranslator,
        urlFactoryBuilderProvider = urlFactoryBuilderProvider,
    )

    private val sessionData = mockk<RetailerSessionData>(relaxed = true)
    private val brand = Brand(token = BRAND_TOKEN.id)
    private val retailer = Retailer(token = RETAILER_TOKEN.id, country = "FRA")

    private val shipToAddress = RetailerShipToAddress(
        ShippingCostAddressData(
            token = null,
            country = Country.USA,
            state = null,
            city = null,
            postalCode = POSTAL_CODE,
            latLong = null,
            uspsType = null,
        ),
    )

    @BeforeEach
    fun setUp() {
        every { clock.currentDateTime() } returns NOW
        every { actionScopedRequestInformationProvider.getIfInScope() } returns null
        every { settings.get(sessionData, PDP_INFO_HIERARCHY_REDESIGN_ATF_260810) } returns true
        every { settings.get(EXCLUDE_GFS_FROM_FREE_SHIPPING_DEDUP_261020) } returns false
        stubExclusivityShippingRow(enabled = true)
        stubEnhancedShippingEstimate(enabled = false)
        every { stringTranslator.get(any<String>()) } answers { firstArg() }
        every { stringTranslator.get(any<String>(), *anyVararg()) } answers {
            call.invocation.args.flatMap { if (it is Array<*>) it.toList() else listOf(it) }
                .joinToString(ARG_SEPARATOR)
        }
        every { stringTranslator.get(any<String>(), any<Map<String, Any>>()) } answers {
            (listOf(firstArg<String>()) + secondArg<Map<String, Any>>().values).joinToString(ARG_SEPARATOR)
        }
        every { stringTranslator.getCountryName(any()) } answers { firstArg<Country>().name }
    }

    // The redesign gate is the producer's first branch; off means the whole block is absent.
    @Test
    fun `produces nothing when the above-the-fold redesign is off`() {
        every { settings.get(sessionData, PDP_INFO_HIERARCHY_REDESIGN_ATF_260810) } returns false

        assertThat(produce()).isNull()
    }

    // The made-in country is read off EnhancedProductData rather than BaseProductData, because Layout's
    // BaseProductData carries a LayoutProduct where this producer needs the Product proto. The made-in sentence key
    // is only reachable when a made-in country is present, and the interpolated arguments pin that the value itself
    // is carried through — made-in and ships-from are deliberately different countries so they cannot be confused.
    @Test
    fun `carries the made-in country from the enhanced product data into the ships-from sentence`() {
        val text = allText(produce(madeIn = Country.ITA))

        assertThat(text).anyMatch {
            "pdp.shipping_and_policies.duties.made_in_ships_from|ITA|CHN" in it
        }
    }

    @Test
    fun `omits the made-in clause when the product has no made-in country`() {
        val text = allText(produce(madeIn = null))

        assertThat(text).noneMatch { "made_in_ships_from" in it }
        assertThat(text).anyMatch { "duties.ships_from" in it }
    }

    // The postal-code destination is gated on the experiment, not merely on an address being resolvable: the
    // control arm must not get "…to 94103" appended even though the address is available on the graph input.
    @Test
    fun `omits the destination postal code when the enhanced-estimate experiment is off`() {
        stubEnhancedShippingEstimate(enabled = false)

        val text = allText(produce())

        assertThat(text).noneMatch { POSTAL_CODE in it }
        assertThat(text).noneMatch { "ships_to" in it }
    }

    // The `ships_to` keys are reachable only when resolveShipToPostalCode returned a value, which is what this port
    // rewired, and the address the port now takes off the graph is the one whose postal code gets rendered.
    @Test
    fun `uses the destination sentence when the enhanced-estimate experiment is on`() {
        stubEnhancedShippingEstimate(enabled = true)

        val result = produce()

        assertThat(allText(result)).anyMatch { "ships_to" in it }
        assertThat(buttonLabels(result)).contains(POSTAL_CODE)
        assertThat(result!!.shippingSectionHeaderText).isEqualTo("Shipping & policies")
    }

    // A linked context is the only variant carrying a help link, and the tariff copy renders it as the destination of
    // an inline link button. Passing the context through intact rather than rebuilding it is what keeps that link
    // available, so the destination — not just the sentence variant — is what this pins.
    @Test
    fun `renders the linked-context tariff copy for a USA duties context`() {
        val context = LinkedShipsFromContext(
            shipsFromCountry = Country.CHN,
            dutyStatus = ShipmentDuties.USA_DUTIES,
            helpLink = HELP_LINK,
        )

        val result = produce(shipsFromContext = context)

        assertThat(allText(result)).anyMatch { "usa_tariffs" in it }
        assertThat(linkDestinations(result)).containsExactly(HELP_LINK)
    }

    @Test
    fun `bolded free-returns copy without a tooltip renders EMPHASIS and does not throw`() {
        for (tooltip in listOf(null, "")) {
            val result = produce(
                productFreeReturnsMessage = InformationMessage(
                    text = "Eligible for <b>free returns</b>",
                    tooltip = tooltip,
                ),
            )

            with(result!!.rows.last()) {
                assertThat(icon?.icon?.type).isEqualTo(FaireIcon.Type.RETURNS)
                assertThat(this.tooltip).isNull()
                val segment = contents.last().text?.segments?.singleOrNull()
                assertThat(segment?.content).isEqualTo("free returns")
                assertThat(segment?.decorators).containsExactly(RichTextDecorator.EMPHASIS)
                assertThat(contents.last().tooltip).isNull()
            }
        }
    }

    @Test
    fun `web exclusivity available row renders Learn more as an inline link`() {
        val helpLink = "https://www.faire.com/exclusivity?brandToken=b_1"
        val result = produce(
            productExclusivityMessage = InformationMessage(
                text = "Acme is eligible for exclusivity in your area.",
                ctaText = "Learn more",
                helpLink = helpLink,
            ),
        )

        val exclusivityRow = result!!.rows.last()
        assertThat(exclusivityRow.icon?.icon?.type).isEqualTo(FaireIcon.Type.EXCLUSIVITY)
        assertThat(buttonLabels(result)).contains("Learn more")
        assertThat(linkDestinations(result)).containsExactly(helpLink)
        assertThat(exclusivityRow.action).isNull()
    }

    @Test
    fun `native exclusivity available row renders Learn more as underlined text and makes the whole row tappable`() {
        setMobileApp()
        val helpLink = "https://www.faire.com/exclusivity?brandToken=b_1"
        val result = produce(
            productExclusivityMessage = InformationMessage(
                text = "Acme is eligible for exclusivity in your area.",
                ctaText = "Learn more",
                helpLink = helpLink,
            ),
        )

        val exclusivityRow = result!!.rows.last()
        assertThat(exclusivityRow.icon?.icon?.type).isEqualTo(FaireIcon.Type.EXCLUSIVITY)
        assertThat(exclusivityRow.contents).hasSize(2)
        assertThat(exclusivityRow.contents[0].text?.segments?.map { it.content })
            .containsExactly("Acme is eligible for exclusivity in your area. ")
        with(exclusivityRow.contents[1].text?.segments?.singleOrNull()) {
            assertThat(this?.content).isEqualTo("Learn more")
            assertThat(this?.decorators).containsExactly(RichTextDecorator.UNDERLINE)
        }
        with(exclusivityRow.action?.navigate) {
            assertThat(this?.newTabLink).isEqualTo(helpLink)
            assertThat(this?.link).isNull()
        }
    }

    @Test
    fun `exclusivity active message with no help link is a text-only shipping row`() {
        val result = produce(
            productExclusivityMessage = InformationMessage(
                text = "Spend $50 more to meet your exclusivity agreement.",
                ctaText = "View details",
            ),
        )

        with(result!!.rows.last()) {
            assertThat(icon?.icon?.type).isEqualTo(FaireIcon.Type.EXCLUSIVITY)
            assertThat(contents.single().text?.segments?.singleOrNull()?.content)
                .isEqualTo("Spend $50 more to meet your exclusivity agreement.")
            assertThat(action).isNull()
        }
    }

    @Test
    fun `omits the exclusivity row when the shipping-row setting is off`() {
        stubExclusivityShippingRow(enabled = false)
        val result = produce(
            productExclusivityMessage = InformationMessage(
                text = "Acme is eligible for exclusivity in your area.",
                ctaText = "Learn more",
                helpLink = "https://www.faire.com/exclusivity?brandToken=b_1",
            ),
        )

        assertThat(result!!.rows.map { it.icon?.icon?.type }).doesNotContain(FaireIcon.Type.EXCLUSIVITY)
    }

    @Test
    fun `omits the exclusivity row when there is no exclusivity message`() {
        assertThat(produce()!!.rows.map { it.icon?.icon?.type }).doesNotContain(FaireIcon.Type.EXCLUSIVITY)
    }

    private fun setMobileApp() {
        every { actionScopedRequestInformationProvider.getIfInScope() } returns mockk<RequestInformation> {
            every { isMobileApp } returns true
        }
    }

    private fun stubEnhancedShippingEstimate(enabled: Boolean) {
        every {
            darkReadAwareSettings.getAndMaybeRecordAssignment(RETAILER_TOKEN, ENHANCED_SHIPPING_ESTIMATE_UX_260505)
        } returns enabled
    }

    private fun stubExclusivityShippingRow(enabled: Boolean) {
        every {
            settings.get(sessionData, PDP_EXCLUSIVITY_SHIPPING_ROW_261022)
        } returns enabled
    }

    private fun produce(
        madeIn: Country? = Country.ITA,
        shipsFromContext: ProductPageShipsFromContext = PlainShipsFromContext(
            shipsFromCountry = Country.CHN,
            dutyStatus = ShipmentDuties.DUTIES,
        ),
        productFreeReturnsMessage: InformationMessage? = null,
        productExclusivityMessage: InformationMessage? = null,
    ): PdpShippingInformation? = producer.produces(
        sessionData = sessionData,
        brand = brand,
        retailer = retailer,
        productData = EnhancedProductProducer.EnhancedProductData(
            product = Product(token = "p_1"),
            capitalizedProductName = UserTranslatedString(),
            capitalizedProductDescription = null,
            madeIn = madeIn,
        ),
        estimatedGetByDateRangeFormatted = null,
        shipsFromContext = shipsFromContext,
        shouldHidePreorderableProduct = true,
        trialNuxBanner = null,
        productFreeReturnsMessage = productFreeReturnsMessage,
        productExclusivityMessage = productExclusivityMessage,
        shippingSectionHeaderText = "Shipping & policies",
        retailerShipToAddress = shipToAddress,
    )

    private fun allText(result: PdpShippingInformation?): List<String> {
        return result?.rows.orEmpty()
            .flatMap { it.contents }
            .mapNotNull { it.text }
            .flatMap { it.segments }
            .mapNotNull { it.content }
    }

    private fun buttonLabels(result: PdpShippingInformation?): List<String> {
        return result?.rows.orEmpty()
            .flatMap { it.contents }
            .mapNotNull { it.button?.buttonUIElement?.label }
    }

    private fun linkDestinations(result: PdpShippingInformation?): List<String> {
        return result?.rows.orEmpty()
            .flatMap { it.contents }
            .mapNotNull { it.button }
            .flatMap { it.onClick }
            .mapNotNull { it.navigate?.newTabLink }
    }
}
