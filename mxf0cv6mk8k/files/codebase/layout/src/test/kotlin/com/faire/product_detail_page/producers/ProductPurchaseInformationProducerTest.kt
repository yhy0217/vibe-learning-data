package com.faire.product_detail_page.producers

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.cache.WireAdapter
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionData
import com.faire.core.time.Clock
import com.faire.layout.shipments.LayoutImportShipmentInfoGenerator.ProductPageShipsFromInfo
import com.faire.layout.shipments.LayoutImportShipmentInfoGenerator.ShipmentDuties
import com.faire.localization.ImplicitLocaleStringTranslator
import com.faire.pdp.PdpSetting.VERIFIED_PRICE_BADGE_XP_260601
import com.faire.pdp.ProductPageSetting.VERIFIED_PRICE_BADGE_REDESIGN_XP_261013
import com.faire.pricing_parity.VerifiedExternalPrice
import com.faire.pricing_parity.VerifiedExternalPriceBadgeType
import com.faire.pricing_parity.VerifiedExternalPriceSource
import com.faire.proto.data.InformationMessage
import com.faire.proto.data.ItemPromoPrice
import com.faire.proto.data.Product
import com.faire.proto.data.ProductCustomization
import com.faire.proto.data.ProductCustomizationTypeEnum.CustomizationType
import com.faire.proto.data.ProductCustomizationV2
import com.faire.proto.data.ProductCustomizationsV2
import com.faire.proto.data.ProductPageResponse.PdpProduct
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.joda.time.DateTime
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private val OPTION_TOKEN = Token.generate<PRODUCT_OPTION>()
private val OLDER_TIMESTAMP = DateTime(1_700_000_000_000L)
private val NEWER_TIMESTAMP = DateTime(1_800_000_000_000L)

private val PRODUCT = Product(token = "p_test_product", isNew = true)

private val SHIPS_FROM_INFO = ProductPageShipsFromInfo(
    message = InformationMessage(text = "Ships from Italy"),
    dutyStatus = ShipmentDuties.DUTIES,
)

private val MSRP_VERIFICATION = VerifiedExternalPrice(
    source = VerifiedExternalPriceSource.PRODUCT_UNIVERSE,
    externalObservedAt = OLDER_TIMESTAMP,
    badgeType = VerifiedExternalPriceBadgeType.VERIFIED_PRICE,
)
private val WSP_VERIFICATION = VerifiedExternalPrice(
    source = VerifiedExternalPriceSource.SHOPIFY_INTEGRATED,
    externalObservedAt = NEWER_TIMESTAMP,
    badgeType = VerifiedExternalPriceBadgeType.VERIFIED_WSP_PRICE,
)

private const val COPY = "verified-price-copy"

private val MAX_OPTION_PRICE = ProductMaxOptionPriceProducer.MaxOptionPrice(
    wholesalePrice = moneyOf(35_00L, CurrencyUnit.USD),
    retailPrice = moneyOf(60_00L, CurrencyUnit.USD),
)

private val NO_TESTER_PRICES = TesterPricesProducer.TesterPrices(
    testerPrice = null,
    testerPromoPrice = null,
    options = mapOf(),
)

private val TEXT_CUSTOMIZATION = ProductCustomization(
    token = "pc_text",
    type = CustomizationType.TEXT,
    active = true,
    instructions = "Name to engrave",
)
private val NO_CUSTOMIZATIONS = ProductCustomizationsProducer.ProductCustomizations(
    customizations = listOf(),
    customizationsV2 = null,
)

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class ProductPurchaseInformationProducerTest {
    private val clock = mockk<Clock>()
    private val settings = mockk<Settings>()
    private val wireAdapter = mockk<WireAdapter>()
    private val stringTranslator = mockk<ImplicitLocaleStringTranslator>()
    private val sessionData = mockk<RetailerSessionData>()

    private val producer = ProductPurchaseInformationProducer(
        clock = clock,
        settings = settings,
        wireAdapter = wireAdapter,
    )

    @BeforeEach
    fun setUp() {
        every { wireAdapter.getStringTranslator() } returns stringTranslator
        every { stringTranslator.get(any<String>()) } returns COPY
        stubBadgeSettings(legacy = false, serverDriven = false)
    }

    @Test
    fun `passes the import shipment message text through`() {
        val result = produce()

        assertThat(result.importShipmentInfo).isEqualTo("Ships from Italy")
    }

    @Test
    fun `serves the max option prices instead of the product's own fields`() {
        val result = produce(
            product = PRODUCT.copy(
                maxOptionWholesalePrice = moneyOf(1_00L, CurrencyUnit.USD),
                maxOptionRetailPrice = moneyOf(2_00L, CurrencyUnit.USD),
            ),
        )

        with(result) {
            assertThat(maxOptionWholesalePrice).isEqualTo(MAX_OPTION_PRICE.wholesalePrice)
            assertThat(maxOptionRetailPrice).isEqualTo(MAX_OPTION_PRICE.retailPrice)
        }
    }

    @Test
    fun `produces no verified prices when the session has no retailer`() {
        val visitorSessionData = mockk<SessionData>()
        every { visitorSessionData.retailerToken } returns null

        val result = producer.produces(
            product = PRODUCT,
            shipsFromInfo = SHIPS_FROM_INFO,
            isMidPricePointBrandApparelProduct = false,
            sellThroughRate = null,
            verifiedExternalPrices = verifiedPricesFor(MSRP_VERIFICATION),
            sessionData = visitorSessionData,
            productCustomizations = NO_CUSTOMIZATIONS,
            maxOptionPrice = MAX_OPTION_PRICE,
            testerPrices = NO_TESTER_PRICES,
        )

        assertThat(result.verifiedExternalPricesByOptionToken).isEmpty()
    }

    @Test
    fun `produces no verified prices when both badge experiments are in control`() {
        val result = produce(verifiedExternalPrices = verifiedPricesFor(MSRP_VERIFICATION, WSP_VERIFICATION))

        assertThat(result.verifiedExternalPricesByOptionToken).isEmpty()
    }

    // The legacy badgeType only ever expressed MSRP, so a WSP-only verification produces no entry at all on
    // the legacy arm rather than an entry the client would render as MSRP.
    @Test
    fun `legacy arm alone emits the badge type without copy for an MSRP verification`() {
        stubBadgeSettings(legacy = true, serverDriven = false)

        val badge = singleBadge(verifiedPricesFor(MSRP_VERIFICATION))

        assertThat(badge.badgeType).isEqualTo(PdpProduct.VerifiedExternalPrice.BadgeType.VERIFIED_PRICE)
        assertThat(badge.badgeLabel).isNull()
        assertThat(badge.badgeIcon).isNull()
        assertThat(badge.verificationTypes).containsExactly(PdpProduct.VerifiedExternalPrice.VerificationType.MSRP)
    }

    @Test
    fun `legacy arm alone emits nothing for a WSP-only verification`() {
        stubBadgeSettings(legacy = true, serverDriven = false)

        val result = produce(verifiedExternalPrices = verifiedPricesFor(WSP_VERIFICATION))

        assertThat(result.verifiedExternalPricesByOptionToken).isEmpty()
    }

    // The legacy enum stays unset on the server-driven arm so a client that understands badgeLabel renders the
    // server copy rather than the hard-coded MSRP badge.
    @Test
    fun `server-driven arm alone emits copy without the legacy badge type`() {
        stubBadgeSettings(legacy = false, serverDriven = true)

        val badge = singleBadge(verifiedPricesFor(WSP_VERIFICATION))

        assertThat(badge.badgeType).isNull()
        assertThat(badge.badgeLabel).isEqualTo(COPY)
        assertThat(badge.badgeIcon).isNotNull()
        assertThat(badge.verificationTypes).containsExactly(PdpProduct.VerifiedExternalPrice.VerificationType.WSP)
    }

    @Test
    fun `both arms emit the legacy badge type alongside the copy for an MSRP verification`() {
        stubBadgeSettings(legacy = true, serverDriven = true)

        val badge = singleBadge(verifiedPricesFor(MSRP_VERIFICATION))

        assertThat(badge.badgeType).isEqualTo(PdpProduct.VerifiedExternalPrice.BadgeType.VERIFIED_PRICE)
        assertThat(badge.badgeLabel).isEqualTo(COPY)
    }

    // Pins the combination rule the shared resolver owns: the oldest of the two timestamps, with the source
    // taken from the MSRP row.
    @Test
    fun `an option verified on both prices reports the oldest timestamp and the MSRP source`() {
        stubBadgeSettings(legacy = true, serverDriven = true)

        val badge = singleBadge(verifiedPricesFor(WSP_VERIFICATION, MSRP_VERIFICATION))

        assertThat(badge.verifiedAt).isEqualTo(OLDER_TIMESTAMP.millis)
        assertThat(badge.source).isEqualTo(PdpProduct.VerifiedExternalPrice.Source.PRODUCT_UNIVERSE)
        assertThat(badge.verificationTypes).containsExactly(
            PdpProduct.VerifiedExternalPrice.VerificationType.MSRP,
            PdpProduct.VerifiedExternalPrice.VerificationType.WSP,
        )
    }

    @Test
    fun `serves the produced tester prices instead of the product's`() {
        val producedTesterPrices = NO_TESTER_PRICES.copy(
            testerPrice = moneyOf(9_00L, CurrencyUnit.EUR),
            testerPromoPrice = ItemPromoPrice(discountBps = 10_00L),
        )

        val result = produce(
            product = PRODUCT.copy(
                testerPrice = moneyOf(10_00L, CurrencyUnit.USD),
                testerPromoPrice = ItemPromoPrice(discountBps = 20_00L),
            ),
            testerPrices = producedTesterPrices,
        )

        with(result) {
            assertThat(testerPrice).isEqualTo(producedTesterPrices.testerPrice)
            assertThat(testerPromoPrice).isEqualTo(producedTesterPrices.testerPromoPrice)
        }
    }

    @Test
    fun `derives isNew from the clock when the product does not carry it`() {
        every { clock.currentDateTime() } returns DateTime(0L)

        val result = produce(product = PRODUCT.copy(isNew = null, createdAt = 0L))

        assertThat(result.isNew).isNotNull()
    }

    private fun singleBadge(
        verifiedExternalPrices: VerifiedExternalPricesByOptionToken,
    ): PdpProduct.VerifiedExternalPrice {
        val result = produce(verifiedExternalPrices = verifiedExternalPrices)
        return result.verifiedExternalPricesByOptionToken.values.single()
    }

    private fun stubBadgeSettings(legacy: Boolean, serverDriven: Boolean) {
        every { settings.get(sessionData, VERIFIED_PRICE_BADGE_XP_260601) } returns legacy
        every { settings.get(sessionData, VERIFIED_PRICE_BADGE_REDESIGN_XP_261013) } returns serverDriven
    }

    private fun verifiedPricesFor(
        vararg verifications: VerifiedExternalPrice,
    ): VerifiedExternalPricesByOptionToken = VerifiedExternalPricesByOptionToken(
        mapOf(OPTION_TOKEN to verifications.toList()),
    )

    @Test
    fun `serves the produced customizations`() {
        val productCustomizations = ProductCustomizationsProducer.ProductCustomizations(
            customizations = listOf(TEXT_CUSTOMIZATION),
            customizationsV2 = ProductCustomizationsV2(customizations = listOf(ProductCustomizationV2(token = "pc_text"))),
        )

        val result = produce(productCustomizations = productCustomizations)

        assertThat(result.customizations).isEqualTo(productCustomizations.customizations)
        assertThat(result.customizationsV2).isEqualTo(productCustomizations.customizationsV2)
    }

    private fun produce(
        product: Product = PRODUCT,
        verifiedExternalPrices: VerifiedExternalPricesByOptionToken =
            VerifiedExternalPricesByOptionToken(mapOf()),
        productCustomizations: ProductCustomizationsProducer.ProductCustomizations = NO_CUSTOMIZATIONS,
        testerPrices: TesterPricesProducer.TesterPrices = NO_TESTER_PRICES,
    ): PdpProduct.PurchaseInformation = producer.produces(
        product = product,
        shipsFromInfo = SHIPS_FROM_INFO,
        isMidPricePointBrandApparelProduct = false,
        sellThroughRate = null,
        verifiedExternalPrices = verifiedExternalPrices,
        sessionData = sessionData,
        productCustomizations = productCustomizations,
        maxOptionPrice = MAX_OPTION_PRICE,
        testerPrices = testerPrices,
    )
}
