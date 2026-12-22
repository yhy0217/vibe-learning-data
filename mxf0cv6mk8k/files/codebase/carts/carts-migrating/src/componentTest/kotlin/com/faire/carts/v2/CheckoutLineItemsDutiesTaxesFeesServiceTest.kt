package com.faire.carts.v2

import com.faire.address.Country
import com.faire.carts.DutiesAndTaxesType.Companion.ESTIMATED_BROKERAGE_FEES
import com.faire.carts.DutiesAndTaxesType.Companion.GUARANTEED_DUTY
import com.faire.carts.DutiesAndTaxesType.Companion.GUARANTEED_FEES
import com.faire.carts.DutiesAndTaxesType.Companion.GUARANTEED_TAXES
import com.faire.carts.DutiesAndTaxesType.Companion.LANDED_COST
import com.faire.carts.DutiesAndTaxesType.Companion.OUTPUT
import com.faire.carts.migrating.CartsMigratingSetting.ENABLE_COMBINED_DTFS_UX_260727
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.core.cache.FakeCaffeineProviderModule
import com.faire.core.localization.NoopLocalizationModule
import com.faire.core.localization.TestActionScopedCurrencyLocaleKeyModule
import com.faire.core.localization.TestStringTranslatorModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.money.moneyOf
import com.faire.core.session.ActionScopedHttpServletRequestModule
import com.faire.core.session.ActionScopedRequestInformationModule
import com.faire.core.session.TestSessionDataProvider
import com.faire.money.ConversionRateRetriever
import com.faire.money.FakeConversionRateRetriever
import com.faire.money.TestMoneyChangerModule
import com.faire.orders.CalculatedBrandOrder
import com.faire.orders.CalculatedBrandOrdersGroup
import com.faire.orders.CalculatedOrder
import com.faire.orders.CalculatedTaxItem
import com.faire.persistence.FakeMysqlModule
import com.faire.proto.data.BrandOrder
import com.faire.proto.data.BrandOrder.FreeDutiesReason.INSIDER_FREE_DUTIES
import com.faire.proto.data.CurrencyConversionRate
import com.faire.proto.data.FaireIcon
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.LineItemStyle
import com.faire.proto.data.MessageModal.MessageModalType.DTF_NON_UPFRONT
import com.faire.proto.data.MessageModal.MessageModalType.DTF_UPFRONT
import com.faire.proto.data.OrderSummaryLineItem
import com.faire.proto.data.OrderSummaryLineItem.LineItemPlacement.EXCLUDED_FROM_TOTAL
import com.faire.proto.data.Retailer
import com.faire.proto.data.TaxDetail
import com.faire.proto.data.TaxItem
import com.faire.proto.iso3166.ISO3166Alpha3
import com.faire.settings.FakeAudienceProfileLookupModule
import com.faire.settings.SettingsMutator
import com.faire.settings.TestSettingsModule
import com.faire.shipments.guaranteed_dtf.FakeGuaranteedDtfEligibilityChecker
import com.faire.shipments.guaranteed_dtf.FakeGuaranteedDtfEligibilityCheckerModule
import com.faire.taxes.CoreTaxNameProviderModule
import com.faire.test.FaireTestRule
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.junit.Before
import org.junit.Rule
import org.junit.Test

private const val BILLED_SEPARATELY_LINE_NAME = "Billed separately by carrier"
private const val ESTIMATED_IMPORT_FEES_LINE_NAME = "Est. import fees"
private const val ESTIMATED_TAX_LINE_NAME = "Est. VAT"

@TagProductArea(ProductArea.CHECKOUT)
internal class CheckoutLineItemsDutiesTaxesFeesServiceTest {
    @get:Rule
    val rule: FaireTestRule = FaireTestRule.Builder()
        .extraModules(
            TestSettingsModule(),
            FakeCaffeineProviderModule(),
            FakeMysqlModule,
            FakeAudienceProfileLookupModule,
            NoopLocalizationModule(onlyBindLocaleKey = true),
            TestActionScopedCurrencyLocaleKeyModule(),
            ActionScopedRequestInformationModule,
            ActionScopedHttpServletRequestModule,
            TestStringTranslatorModule,
            TestMoneyChangerModule,
            CoreTaxNameProviderModule,
            FakeGuaranteedDtfEligibilityCheckerModule,
            object : KAbstractModule() {
                override fun configure() {
                    bind<ConversionRateRetriever>().to<FakeConversionRateRetriever>()
                }
            },
        )
        .build()

    @Inject
    private lateinit var service: CheckoutLineItemsDutiesTaxesFeesService

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var sessionDataProvider: TestSessionDataProvider

    @Inject
    private lateinit var guaranteedDtfEligibilityChecker: FakeGuaranteedDtfEligibilityChecker

    private val retailerToken = Token.generate<RETAILER>()
    private val brandToken = Token.generate<BRAND>()
    private val currency = CurrencyUnit.USD
    private val retailer = Retailer(token = retailerToken.id, currency = currency.code)

    private val dutiesAmount = moneyOf(50_00L, currency)
    private val vatAmount = moneyOf(30_00L, currency)
    private val brokerageFees = moneyOf(20_00L, currency)
    private val taxDetails = listOf(
        TaxDetail(amount = dutiesAmount, taxType = LANDED_COST),
        TaxDetail(amount = vatAmount, taxType = OUTPUT, name = "VAT"),
        TaxDetail(amount = brokerageFees, taxType = ESTIMATED_BROKERAGE_FEES),
    )
    private val dutiesAndFeesTaxDetails = listOf(
        TaxDetail(amount = dutiesAmount, taxType = LANDED_COST),
        TaxDetail(amount = brokerageFees, taxType = ESTIMATED_BROKERAGE_FEES),
    )
    private val guaranteedTaxDetails = listOf(
        TaxDetail(amount = dutiesAmount, taxType = GUARANTEED_DUTY),
        TaxDetail(amount = vatAmount, taxType = GUARANTEED_TAXES),
        TaxDetail(amount = brokerageFees, taxType = GUARANTEED_FEES),
    )

    @Before
    fun setUp() {
        sessionDataProvider.setRetailerUser(retailerToken)
    }

    @Test
    fun `splits duties, tax and fees into separate lines when the combined UX is off`() {
        settingsMutator.writeSingleValue(ENABLE_COMBINED_DTFS_UX_260727, false)

        val lineItems = addDutiesTaxesFeesLineItems()

        assertThat(lineItems.map { it.name }).containsExactly(
            BILLED_SEPARATELY_LINE_NAME,
            ESTIMATED_TAX_LINE_NAME,
            ESTIMATED_IMPORT_FEES_LINE_NAME,
        )
    }

    @Test
    fun `combines duties, tax and fees into a single line for an EU destination`() {
        val lineItems = addDutiesTaxesFeesLineItems(destinationCountry = Country.DEU)

        assertThat(lineItems).hasSize(1)
        with(lineItems.single()) {
            assertThat(name).isEqualTo("Est. duties, VAT & fees")
            assertThat(valueMoney).isEqualTo(moneyOf(100_00L, currency))
            assertThat(style).isEqualTo(LineItemStyle.FEES_EXCLUDED_FROM_TOTAL)
            assertThat(lineItemPlacement).isEqualTo(EXCLUDED_FROM_TOTAL)
            assertThat(tooltipText).isNull()
        }
    }

    @Test
    fun `emits the disclaimer, link and learn more modal alongside the combined line`() {
        val lineItems = addDutiesTaxesFeesLineItems(destinationCountry = Country.DEU)

        val lineItemMessage = lineItems.single().lineItemMessage!!
        with(lineItemMessage) {
            assertThat(message).isEqualTo(
                "The carrier will bill you for duties, VAT & fees. Your order may be held until paid.",
            )
            assertThat(ctaText).isEqualTo("See details")
            assertThat(ctaUrl).isNull()
        }
        val ctaModal = lineItemMessage.ctaModal!!
        with(ctaModal) {
            assertThat(title).isEqualTo("How duties, VAT & carrier fees work")
            assertThat(type).isEqualTo(DTF_NON_UPFRONT)
            assertThat(dismissCta?.text).isEqualTo("Got it")
        }
        assertThat(ctaModal.modalBodyItems).hasSize(2)
        with(ctaModal.modalBodyItems[0]) {
            assertThat(icon).isEqualTo(FaireIcon(type = FaireIcon.Type.DOLLAR))
            assertThat(title).isEqualTo("Estimated duties, VAT & carrier fees")
            assertThat(body).isEqualTo(
                "This international order is subject to duties, VAT, and carrier fees. " +
                    "We estimate this upfront to provide cost transparency.",
            )
        }
        with(ctaModal.modalBodyItems[1]) {
            assertThat(icon).isEqualTo(FaireIcon(type = FaireIcon.Type.EARN))
            assertThat(title).isEqualTo("You’re responsible for paying the carrier")
            assertThat(body).isEqualTo(lineItemMessage.message)
        }
    }

    @Test
    fun `keeps the combined line with the carrier message inside the brand total on side carts`() {
        val lineItems = addDutiesTaxesFeesLineItems(destinationCountry = Country.DEU, isSideCart = true)

        assertThat(lineItems).hasSize(1)
        with(lineItems.single()) {
            assertThat(name).isEqualTo("Est. duties, VAT & fees")
            assertThat(valueMoney).isEqualTo(moneyOf(100_00L, currency))
            assertThat(style).isNull()
            assertThat(lineItemPlacement).isNull()
            assertThat(lineItemMessage?.message).isEqualTo(
                "The carrier will bill you for duties, VAT & fees. Your order may be held until paid.",
            )
            assertThat(lineItemMessage?.ctaModal?.type).isEqualTo(DTF_NON_UPFRONT)
        }
    }

    @Test
    fun `names the tax GST for a Canadian destination`() {
        val lineItems = addDutiesTaxesFeesLineItems(destinationCountry = Country.CAN)

        assertCombinedDtfCopy(
            lineItem = lineItems.single(),
            name = "Est. duties, GST & fees",
            disclaimer = "The carrier will bill you for duties, GST & fees. Your order may be held until paid.",
            modalTitle = "How duties, GST & carrier fees work",
            modalItem1Title = "Estimated duties, GST & carrier fees",
            modalItem1Body = "This international order is subject to duties, GST, and carrier fees. " +
                "We estimate this upfront to provide cost transparency.",
        )
    }

    @Test
    fun `names the tax generically for a destination with neither VAT nor GST`() {
        val lineItems = addDutiesTaxesFeesLineItems(destinationCountry = Country.JPN)

        assertCombinedDtfCopy(
            lineItem = lineItems.single(),
            name = "Est. duties, taxes & fees",
            disclaimer = "The carrier will bill you for duties, taxes & fees. Your order may be held until paid.",
            modalTitle = "How duties, taxes & carrier fees work",
            modalItem1Title = "Estimated duties, taxes & carrier fees",
            modalItem1Body = "This international order is subject to duties, taxes, and carrier fees. " +
                "We estimate this upfront to provide cost transparency.",
        )
    }

    @Test
    fun `names the tax generically when the destination country is unknown`() {
        val lineItems = addDutiesTaxesFeesLineItems(destinationCountry = null)

        assertThat(lineItems.single().name).isEqualTo("Est. duties, taxes & fees")
    }

    @Test
    fun `names the line for duties and fees when the cart has no import tax`() {
        val lineItems = addDutiesTaxesFeesLineItems(estimatedTaxDetails = dutiesAndFeesTaxDetails)

        assertThat(lineItems).hasSize(1)
        assertThat(lineItems.single().valueMoney).isEqualTo(moneyOf(70_00L, currency))
        assertCombinedDtfCopy(
            lineItem = lineItems.single(),
            name = "Est. duties & fees",
            disclaimer = "The carrier will bill you for duties & fees. Your order may be held until paid.",
            modalTitle = "How duties & carrier fees work",
            modalItem1Title = "Estimated duties & carrier fees",
            modalItem1Body = "This international order is subject to duties and carrier fees. " +
                "We estimate this upfront to provide cost transparency.",
        )
    }

    @Test
    fun `names the line for fees alone when the cart has no duties or import tax`() {
        val feesOnlyTaxDetails = listOf(TaxDetail(amount = brokerageFees, taxType = ESTIMATED_BROKERAGE_FEES))

        val lineItems = addDutiesTaxesFeesLineItems(estimatedTaxDetails = feesOnlyTaxDetails)

        assertThat(lineItems).hasSize(1)
        assertThat(lineItems.single().valueMoney).isEqualTo(moneyOf(20_00L, currency))
        assertCombinedDtfCopy(
            lineItem = lineItems.single(),
            name = "Est. fees",
            disclaimer = "The carrier will bill you for fees. Your order may be held until paid.",
            modalTitle = "How carrier fees work",
            modalItem1Title = "Estimated carrier fees",
            modalItem1Body = "This international order is subject to carrier fees. " +
                "We estimate this upfront to provide cost transparency.",
        )
    }

    @Test
    fun `charges tax and fees but not duties on the combined line when duties are free`() {
        val lineItems = addDutiesTaxesFeesLineItems(
            destinationCountry = Country.DEU,
            freeDutiesReason = INSIDER_FREE_DUTIES,
        )

        assertThat(lineItems).hasSize(1)
        assertThat(lineItems.single().valueMoney).isEqualTo(moneyOf(50_00L, currency))
        assertCombinedDtfCopy(
            lineItem = lineItems.single(),
            name = "Est. VAT & fees",
            disclaimer = "The carrier will bill you for duties, VAT & fees. Your order may be held until paid.",
            modalTitle = "How duties, VAT & carrier fees work",
            modalItem1Title = "Estimated duties, VAT & carrier fees",
            modalItem1Body = "This international order is subject to duties, VAT, and carrier fees. " +
                "We estimate this upfront to provide cost transparency.",
        )
    }

    @Test
    fun `charges fees alone on the combined line when duties are free and there is no import tax`() {
        val lineItems = addDutiesTaxesFeesLineItems(
            estimatedTaxDetails = dutiesAndFeesTaxDetails,
            freeDutiesReason = INSIDER_FREE_DUTIES,
        )

        assertThat(lineItems).hasSize(1)
        assertThat(lineItems.single().valueMoney).isEqualTo(moneyOf(20_00L, currency))
        assertCombinedDtfCopy(
            lineItem = lineItems.single(),
            name = "Est. fees",
            disclaimer = "The carrier will bill you for duties & fees. Your order may be held until paid.",
            modalTitle = "How duties & carrier fees work",
            modalItem1Title = "Estimated duties & carrier fees",
            modalItem1Body = "This international order is subject to duties and carrier fees. " +
                "We estimate this upfront to provide cost transparency.",
        )
    }

    @Test
    fun `excludes duties only for brands with free duties on the combined line`() {
        val paidDutiesBrandToken = Token.generate<BRAND>()

        val lineItems = addDutiesTaxesFeesLineItems(
            estimatedDutiesAndTaxesForBrand = mapOf(
                // Non-filtered taxDetails sum: $100 (duties $50 + VAT $30 + fees $20)
                brandToken to taxDetails,
                // Non-filtered taxDetails sum: $100 (duties $50 + VAT $30 + fees $20)
                paidDutiesBrandToken to taxDetails,
            ),
            totalBrokerageFees = moneyOf(40_00L, currency),
            destinationCountry = Country.DEU,
            freeDutiesReasonByBrand = mapOf(
                brandToken to INSIDER_FREE_DUTIES,
                paidDutiesBrandToken to null,
            ),
        )

        assertThat(lineItems).hasSize(1)
        with(lineItems.single()) {
            assertThat(name).isEqualTo("Est. duties, VAT & fees")
            assertThat(valueMoney).isEqualTo(moneyOf(150_00L, currency))
        }
    }

    @Test
    fun `excludes free-duties brand duties from the combined line when the other brand has none`() {
        val domesticBrandToken = Token.generate<BRAND>()

        val lineItems = addDutiesTaxesFeesLineItems(
            estimatedDutiesAndTaxesForBrand = mapOf(
                brandToken to dutiesAndFeesTaxDetails,
                domesticBrandToken to listOf(),
            ),
            freeDutiesReasonByBrand = mapOf(
                brandToken to INSIDER_FREE_DUTIES,
                domesticBrandToken to null,
            ),
        )

        assertThat(lineItems).hasSize(1)
        assertThat(lineItems.single().valueMoney).isEqualTo(moneyOf(20_00L, currency))
        assertThat(lineItems.single().name).isEqualTo("Est. fees")
    }

    @Test
    fun `omits the separate lines when duties are free and there is no import tax`() {
        settingsMutator.writeSingleValue(ENABLE_COMBINED_DTFS_UX_260727, false)

        val lineItems = addDutiesTaxesFeesLineItems(
            estimatedTaxDetails = dutiesAndFeesTaxDetails,
            freeDutiesReason = INSIDER_FREE_DUTIES,
        )

        assertThat(lineItems).isEmpty()
    }

    @Test
    fun `omits the combined line for retailers eligible for upfront DTFs`() {
        guaranteedDtfEligibilityChecker.upfrontDtfEnabledForRetailer = true
        guaranteedDtfEligibilityChecker.retailerEligibleForUpfrontDtf = true
        guaranteedDtfEligibilityChecker.brandEligibleForUpfrontDtf = true
        guaranteedDtfEligibilityChecker.brandAndCartEligibleForUpfrontDtf = true

        val lineItems = addDutiesTaxesFeesLineItems(
            destinationCountry = Country.DEU,
            guaranteedDtfBrandTokens = setOf(brandToken),
        )

        assertThat(lineItems).noneMatch { it.lineItemMessage?.ctaModal?.type == DTF_NON_UPFRONT }
    }

    @Test
    fun `omits the line when the cart has no duties, tax or fees`() {
        val lineItems = addDutiesTaxesFeesLineItems(
            estimatedTaxDetails = listOf(),
            totalBrokerageFees = moneyOf(0L, currency),
        )

        assertThat(lineItems).isEmpty()
    }

    @Test
    fun `falls back to the separate lines when there is no retailer session`() {
        sessionDataProvider.remove()

        val lineItems = addDutiesTaxesFeesLineItems()

        assertThat(lineItems.map { it.name }).containsExactly(
            BILLED_SEPARATELY_LINE_NAME,
            ESTIMATED_TAX_LINE_NAME,
            ESTIMATED_IMPORT_FEES_LINE_NAME,
        )
    }

    @Test
    fun `shows the streamlined line with the hassle-free message for a streamlined retailer`() {
        enrolInStreamlinedDtf()

        val lineItems = addDutiesTaxesFeesLineItems(
            estimatedTaxDetails = guaranteedTaxDetails,
            destinationCountry = Country.DEU,
            guaranteedDtfBrandTokens = setOf(brandToken),
        )

        with(lineItems.single()) {
            assertThat(name).isEqualTo("Est. duties, VAT & fees")
            assertThat(valueMoney).isEqualTo(moneyOf(100_00L, currency))
            assertThat(style).isEqualTo(LineItemStyle.FEES_EXCLUDED_FROM_TOTAL)
            assertThat(lineItemPlacement).isEqualTo(EXCLUDED_FROM_TOTAL)
            val dtfLineItemMessage = lineItemMessage!!
            assertThat(dtfLineItemMessage.title).isNull()
            assertThat(dtfLineItemMessage.icon).isNull()
            assertThat(dtfLineItemMessage.style).isNull()
            assertThat(dtfLineItemMessage.message)
                .isEqualTo("Hassle-free international order—we handle the import process for you.")
            assertThat(dtfLineItemMessage.ctaText).isEqualTo("See details")
            assertThat(dtfLineItemMessage.ctaModal?.type).isEqualTo(DTF_UPFRONT)
        }
    }

    @Test
    fun `opens the hassle-free modal from the streamlined line`() {
        enrolInStreamlinedDtf()

        val lineItems = addDutiesTaxesFeesLineItems(
            estimatedTaxDetails = guaranteedTaxDetails,
            destinationCountry = Country.DEU,
            guaranteedDtfBrandTokens = setOf(brandToken),
        )

        val ctaModal = lineItems.single().lineItemMessage?.ctaModal!!
        with(ctaModal) {
            assertThat(title).isEqualTo("This order has hassle-free duties, VAT & fees")
            assertThat(type).isEqualTo(DTF_UPFRONT)
            assertThat(dismissCta?.text).isEqualTo("Got it")
        }
        assertThat(ctaModal.modalBodyItems).hasSize(3)
        with(ctaModal.modalBodyItems[0]) {
            assertThat(icon).isEqualTo(FaireIcon(type = FaireIcon.Type.DOLLAR))
            assertThat(title).isEqualTo("Estimated duties, VAT & carrier fees")
            assertThat(body).isEqualTo(
                "This international order is subject to duties, VAT, and carrier fees. " +
                    "We estimate this upfront to provide cost transparency.",
            )
        }
        with(ctaModal.modalBodyItems[1]) {
            assertThat(icon).isEqualTo(FaireIcon(type = FaireIcon.Type.EARN))
            assertThat(title).isEqualTo("We’ll handle the import process on your behalf")
            assertThat(body).isEqualTo(
                "Faire will settle charges with the carrier directly, so your order clears customs without delay.",
            )
        }
        with(ctaModal.modalBodyItems[2]) {
            assertThat(icon).isEqualTo(FaireIcon(type = FaireIcon.Type.CHECK_OUTLINE))
            assertThat(title).isEqualTo("Only pay the actual amount")
            assertThat(body).isEqualTo(
                "We’ll charge the estimated import fees once your order ships and make any adjustments based on " +
                    "the carrier’s final invoice to ensure you only pay the actual amount.",
            )
        }
    }

    @Test
    fun `shows the same streamlined title and message on side carts`() {
        enrolInStreamlinedDtf()

        val lineItems = addDutiesTaxesFeesLineItems(
            estimatedTaxDetails = guaranteedTaxDetails,
            destinationCountry = Country.DEU,
            guaranteedDtfBrandTokens = setOf(brandToken),
            isSideCart = true,
        )

        with(lineItems.single()) {
            assertThat(valueMoney).isEqualTo(moneyOf(100_00L, currency))
            assertThat(style).isNull()
            assertThat(lineItemPlacement).isNull()
            val dtfLineItemMessage = lineItemMessage!!
            assertThat(dtfLineItemMessage.title).isNull()
            assertThat(dtfLineItemMessage.icon).isNull()
            assertThat(dtfLineItemMessage.style).isNull()
            assertThat(dtfLineItemMessage.message)
                .isEqualTo("Hassle-free international order—we handle the import process for you.")
            assertThat(dtfLineItemMessage.ctaText).isEqualTo("See details")
            assertThat(dtfLineItemMessage.ctaModal?.title).isEqualTo("This order has hassle-free duties, VAT & fees")
        }
    }

    @Test
    fun `shows the carrier message on side carts for a streamlined retailer with no eligible brand`() {
        enrolInStreamlinedDtf()

        val lineItems = addDutiesTaxesFeesLineItems(destinationCountry = Country.DEU, isSideCart = true)

        with(lineItems.single().lineItemMessage!!) {
            assertThat(message).isEqualTo(
                "The carrier will bill you for duties, VAT & fees. Your order may be held until paid.",
            )
            assertThat(ctaText).isEqualTo("See details")
            assertThat(ctaModal?.type).isEqualTo(DTF_NON_UPFRONT)
        }
    }

    @Test
    fun `shows only the carrier-billed line for a streamlined retailer when no brand in the cart is eligible`() {
        enrolInStreamlinedDtf()

        val lineItems = addDutiesTaxesFeesLineItems(destinationCountry = Country.DEU)

        with(lineItems.single()) {
            assertThat(name).isEqualTo("Est. duties, VAT & fees")
            assertThat(valueMoney).isEqualTo(moneyOf(100_00L, currency))
            assertThat(lineItemMessage?.style).isNull()
            assertThat(lineItemMessage?.ctaModal?.type).isEqualTo(DTF_NON_UPFRONT)
        }
    }

    @Test
    fun `combines the lines for a streamlined retailer with no eligible brand even when the experiment is off`() {
        settingsMutator.writeSingleValue(ENABLE_COMBINED_DTFS_UX_260727, false)
        enrolInStreamlinedDtf()

        val lineItems = addDutiesTaxesFeesLineItems(destinationCountry = Country.DEU)

        with(lineItems.single()) {
            assertThat(valueMoney).isEqualTo(moneyOf(100_00L, currency))
            assertThat(lineItemMessage?.ctaModal?.type).isEqualTo(DTF_NON_UPFRONT)
        }
    }

    @Test
    fun `shows one line with the per-brand message when a streamlined cart mixes eligible and ineligible brands`() {
        enrolInStreamlinedDtf()
        val ineligibleBrandToken = Token.generate<BRAND>()

        val lineItems = addDutiesTaxesFeesLineItems(
            estimatedDutiesAndTaxesForBrand = mapOf(
                brandToken to guaranteedTaxDetails,
                ineligibleBrandToken to dutiesAndFeesTaxDetails,
            ),
            totalBrokerageFees = moneyOf(40_00L, currency),
            destinationCountry = Country.DEU,
            guaranteedDtfBrandTokens = setOf(brandToken),
        )

        with(lineItems.single()) {
            assertThat(name).isEqualTo("Est. duties, VAT & fees")
            assertThat(valueMoney).isEqualTo(moneyOf(170_00L, currency))
            assertThat(lineItemPlacement).isEqualTo(EXCLUDED_FROM_TOTAL)
            assertThat(lineItemMessage).isEqualTo(
                OrderSummaryLineItem.LineItemMessage(
                    message = "Review the order details to see how duties, VAT, and fees will be handled per brand " +
                        "in this order.",
                ),
            )
        }
    }

    @Test
    fun `explains the invoice and carrier amounts in a tooltip when a streamlined cart mixes eligible and ineligible brands`() {
        enrolInStreamlinedDtf()

        val lineItems = addMixedStreamlinedDtfLineItems()

        assertThat(lineItems.single().tooltipText).isEqualTo(
            "Because we handle the import process for some brands, you’ll see an estimated $100.00 in duties, " +
                "VAT & fees on your invoice. The carrier will bill you for the remaining $70.00.",
        )
    }

    @Test
    fun `omits the mixed tooltip when every brand in the cart is streamlined`() {
        enrolInStreamlinedDtf()

        val lineItems = addDutiesTaxesFeesLineItems(
            estimatedTaxDetails = guaranteedTaxDetails,
            destinationCountry = Country.DEU,
            guaranteedDtfBrandTokens = setOf(brandToken),
        )

        assertThat(lineItems.single().tooltipText).isNull()
    }

    @Test
    fun `omits the mixed tooltip when every brand in the cart is carrier-billed`() {
        enrolInStreamlinedDtf()

        val lineItems = addDutiesTaxesFeesLineItems(destinationCountry = Country.DEU)

        assertThat(lineItems.single().tooltipText).isNull()
    }

    @Test
    fun `keeps the mixed tooltip when a streamlined and carrier-billed cart also has a domestic brand`() {
        enrolInStreamlinedDtf()

        val lineItems = addDutiesTaxesFeesLineItems(
            estimatedDutiesAndTaxesForBrand = mapOf(
                brandToken to guaranteedTaxDetails,
                Token.generate<BRAND>() to dutiesAndFeesTaxDetails,
                Token.generate<BRAND>() to listOf(),
            ),
            totalBrokerageFees = moneyOf(40_00L, currency),
            destinationCountry = Country.DEU,
            guaranteedDtfBrandTokens = setOf(brandToken),
        )

        assertThat(lineItems.single().tooltipText).isEqualTo(
            "Because we handle the import process for some brands, you’ll see an estimated $100.00 in duties, " +
                "VAT & fees on your invoice. The carrier will bill you for the remaining $70.00.",
        )
    }

    @Test
    fun `omits the duties, taxes and fees line when every brand in the cart is domestic`() {
        enrolInStreamlinedDtf()

        val lineItems = addDutiesTaxesFeesLineItems(
            estimatedTaxDetails = listOf(),
            totalBrokerageFees = moneyOf(0L, currency),
            destinationCountry = Country.DEU,
        )

        assertThat(lineItems).isEmpty()
    }

    @Test
    fun `shows the per-brand message when a streamlined cart also has a domestic brand`() {
        enrolInStreamlinedDtf()
        val domesticBrandToken = Token.generate<BRAND>()

        val lineItems = addDutiesTaxesFeesLineItems(
            estimatedDutiesAndTaxesForBrand = mapOf(
                brandToken to guaranteedTaxDetails,
                domesticBrandToken to listOf(),
            ),
            destinationCountry = Country.DEU,
            guaranteedDtfBrandTokens = setOf(brandToken),
        )

        assertThat(lineItems.single().lineItemMessage).isEqualTo(
            OrderSummaryLineItem.LineItemMessage(
                message = "Review the order details to see how duties, VAT, and fees will be handled per brand " +
                    "in this order.",
            ),
        )
        assertThat(lineItems.single().tooltipText).isNull()
    }

    @Test
    fun `shows the per-brand message when a cart mixes carrier-billed and domestic brands`() {
        enrolInStreamlinedDtf()
        val domesticBrandToken = Token.generate<BRAND>()

        val lineItems = addDutiesTaxesFeesLineItems(
            estimatedDutiesAndTaxesForBrand = mapOf(
                brandToken to taxDetails,
                domesticBrandToken to listOf(),
            ),
            destinationCountry = Country.DEU,
        )

        assertThat(lineItems.single().lineItemMessage).isEqualTo(
            OrderSummaryLineItem.LineItemMessage(
                message = "Review the order details to see how duties, VAT, and fees will be handled per brand " +
                    "in this order.",
            ),
        )
        assertThat(lineItems.single().tooltipText).isNull()
    }

    @Test
    fun `shows the streamlined message when every brand is streamlined even if one has no estimate`() {
        enrolInStreamlinedDtf()
        val streamlinedBrandWithoutEstimateToken = Token.generate<BRAND>()

        val lineItems = addDutiesTaxesFeesLineItems(
            estimatedDutiesAndTaxesForBrand = mapOf(
                brandToken to guaranteedTaxDetails,
                streamlinedBrandWithoutEstimateToken to listOf(),
            ),
            destinationCountry = Country.DEU,
            guaranteedDtfBrandTokens = setOf(brandToken, streamlinedBrandWithoutEstimateToken),
        )

        assertThat(lineItems.single().lineItemMessage?.message)
            .isEqualTo("Hassle-free international order—we handle the import process for you.")
    }

    @Test
    fun `shows the per-brand message when a streamlined brand without an estimate is mixed with a carrier-billed brand`() {
        enrolInStreamlinedDtf()
        val streamlinedBrandWithoutEstimateToken = Token.generate<BRAND>()

        val lineItems = addDutiesTaxesFeesLineItems(
            estimatedDutiesAndTaxesForBrand = mapOf(
                brandToken to taxDetails,
                streamlinedBrandWithoutEstimateToken to listOf(),
            ),
            destinationCountry = Country.DEU,
            guaranteedDtfBrandTokens = setOf(streamlinedBrandWithoutEstimateToken),
        )

        assertThat(lineItems.single().lineItemMessage).isEqualTo(
            OrderSummaryLineItem.LineItemMessage(
                message = "Review the order details to see how duties, VAT, and fees will be handled per brand " +
                    "in this order.",
            ),
        )
    }

    @Test
    fun `leaves free duties out only for ineligible brands in a streamlined cart`() {
        enrolInStreamlinedDtf()
        val ineligibleBrandToken = Token.generate<BRAND>()

        val lineItems = addDutiesTaxesFeesLineItems(
            estimatedDutiesAndTaxesForBrand = mapOf(
                brandToken to guaranteedTaxDetails,
                ineligibleBrandToken to dutiesAndFeesTaxDetails,
            ),
            totalBrokerageFees = moneyOf(40_00L, currency),
            destinationCountry = Country.DEU,
            guaranteedDtfBrandTokens = setOf(brandToken),
            freeDutiesReasonByBrand = mapOf(ineligibleBrandToken to INSIDER_FREE_DUTIES),
        )

        assertThat(lineItems.single().valueMoney).isEqualTo(moneyOf(120_00L, currency))
    }

    @Test
    fun `shows the combined line for a streamlined retailer when every brand has free duties`() {
        enrolInStreamlinedDtf()

        val lineItems = addDutiesTaxesFeesLineItems(
            destinationCountry = Country.DEU,
            freeDutiesReason = INSIDER_FREE_DUTIES,
        )

        assertThat(lineItems.single().valueMoney).isEqualTo(moneyOf(50_00L, currency))
        assertCombinedDtfCopy(
            lineItem = lineItems.single(),
            name = "Est. VAT & fees",
            disclaimer = "The carrier will bill you for duties, VAT & fees. Your order may be held until paid.",
            modalTitle = "How duties, VAT & carrier fees work",
            modalItem1Title = "Estimated duties, VAT & carrier fees",
            modalItem1Body = "This international order is subject to duties, VAT, and carrier fees. " +
                "We estimate this upfront to provide cost transparency.",
        )
    }

    @Test
    fun `keeps the upfront DTF lines for an upfront retailer when every brand has free duties`() {
        guaranteedDtfEligibilityChecker.upfrontDtfEnabledForRetailer = true
        guaranteedDtfEligibilityChecker.retailerEligibleForUpfrontDtf = true

        val lineItems = addDutiesTaxesFeesLineItems(
            destinationCountry = Country.DEU,
            freeDutiesReason = INSIDER_FREE_DUTIES,
        )

        assertThat(lineItems.map { it.name }).contains(BILLED_SEPARATELY_LINE_NAME)
        assertThat(lineItems).noneMatch { it.lineItemMessage != null }
    }

    @Test
    fun `shows one unrounded line with the per-brand message for free duties, carrier-billed and streamlined brands`() {
        enrolInStreamlinedDtf()
        val freeDutiesBrandToken = Token.generate<BRAND>()
        val carrierBilledBrandToken = Token.generate<BRAND>()

        val lineItems = addDutiesTaxesFeesLineItems(
            estimatedDutiesAndTaxesForBrand = mapOf(
                brandToken to listOf(
                    TaxDetail(amount = dutiesAmount, taxType = GUARANTEED_DUTY),
                    TaxDetail(amount = moneyOf(30_45L, currency), taxType = GUARANTEED_TAXES),
                    TaxDetail(amount = brokerageFees, taxType = GUARANTEED_FEES),
                ),
                freeDutiesBrandToken to taxDetails,
                carrierBilledBrandToken to dutiesAndFeesTaxDetails,
            ),
            totalBrokerageFees = moneyOf(60_00L, currency),
            destinationCountry = Country.DEU,
            guaranteedDtfBrandTokens = setOf(brandToken),
            freeDutiesReasonByBrand = mapOf(freeDutiesBrandToken to INSIDER_FREE_DUTIES),
        )

        with(lineItems.single()) {
            assertThat(name).isEqualTo("Est. duties, VAT & fees")
            assertThat(valueMoney).isEqualTo(moneyOf(220_45L, currency))
            assertThat(lineItemMessage).isEqualTo(
                OrderSummaryLineItem.LineItemMessage(
                    message = "Review the order details to see how duties, VAT, and fees will be handled per brand " +
                        "in this order.",
                ),
            )
        }
    }

    @Test
    fun `leaves duties out of the line name when only the free duties brand has duties in a three-brand checkout`() {
        enrolInStreamlinedDtf()
        val freeDutiesBrandToken = Token.generate<BRAND>()
        val carrierBilledBrandToken = Token.generate<BRAND>()

        val lineItems = addDutiesTaxesFeesLineItems(
            estimatedDutiesAndTaxesForBrand = mapOf(
                brandToken to listOf(
                    TaxDetail(amount = moneyOf(30_45L, currency), taxType = GUARANTEED_TAXES),
                    TaxDetail(amount = brokerageFees, taxType = GUARANTEED_FEES),
                ),
                freeDutiesBrandToken to taxDetails,
                carrierBilledBrandToken to listOf(
                    TaxDetail(amount = vatAmount, taxType = OUTPUT, name = "VAT"),
                    TaxDetail(amount = brokerageFees, taxType = ESTIMATED_BROKERAGE_FEES),
                ),
            ),
            totalBrokerageFees = moneyOf(60_00L, currency),
            destinationCountry = Country.DEU,
            guaranteedDtfBrandTokens = setOf(brandToken),
            freeDutiesReasonByBrand = mapOf(freeDutiesBrandToken to INSIDER_FREE_DUTIES),
        )

        with(lineItems.single()) {
            assertThat(name).isEqualTo("Est. VAT & fees")
            assertThat(valueMoney).isEqualTo(moneyOf(150_45L, currency))
            assertThat(lineItemMessage).isEqualTo(
                OrderSummaryLineItem.LineItemMessage(
                    message = "Review the order details to see how duties, VAT, and fees will be handled per brand " +
                        "in this order.",
                ),
            )
        }
    }

    @Test
    fun `mentions duties but not tax in the per-brand message when only free duties are estimated and there is no tax`() {
        enrolInStreamlinedDtf()
        val freeDutiesBrandToken = Token.generate<BRAND>()

        val lineItems = addDutiesTaxesFeesLineItems(
            estimatedDutiesAndTaxesForBrand = mapOf(
                brandToken to listOf(TaxDetail(amount = brokerageFees, taxType = GUARANTEED_FEES)),
                freeDutiesBrandToken to dutiesAndFeesTaxDetails,
            ),
            totalBrokerageFees = moneyOf(40_00L, currency),
            destinationCountry = Country.DEU,
            guaranteedDtfBrandTokens = setOf(brandToken),
            freeDutiesReasonByBrand = mapOf(freeDutiesBrandToken to INSIDER_FREE_DUTIES),
        )

        with(lineItems.single()) {
            assertThat(name).isEqualTo("Est. fees")
            assertThat(valueMoney).isEqualTo(moneyOf(40_00L, currency))
            assertThat(lineItemMessage?.message).isEqualTo(
                "Review the order details to see how duties and fees will be handled per brand in this order.",
            )
        }
    }

    @Test
    fun `mentions tax but not duties in the per-brand message when no brand has duties`() {
        enrolInStreamlinedDtf()
        val carrierBilledBrandToken = Token.generate<BRAND>()

        val lineItems = addDutiesTaxesFeesLineItems(
            estimatedDutiesAndTaxesForBrand = mapOf(
                brandToken to listOf(
                    TaxDetail(amount = vatAmount, taxType = GUARANTEED_TAXES),
                    TaxDetail(amount = brokerageFees, taxType = GUARANTEED_FEES),
                ),
                carrierBilledBrandToken to listOf(
                    TaxDetail(amount = vatAmount, taxType = OUTPUT, name = "VAT"),
                    TaxDetail(amount = brokerageFees, taxType = ESTIMATED_BROKERAGE_FEES),
                ),
            ),
            totalBrokerageFees = moneyOf(40_00L, currency),
            destinationCountry = Country.DEU,
            guaranteedDtfBrandTokens = setOf(brandToken),
        )

        assertThat(lineItems.single().lineItemMessage?.message).isEqualTo(
            "Review the order details to see how VAT and fees will be handled per brand in this order.",
        )
    }

    @Test
    fun `shows the combined line for a streamlined retailer mixing free duties and carrier-billed brands`() {
        enrolInStreamlinedDtf()
        val carrierBilledBrandToken = Token.generate<BRAND>()

        val lineItems = addDutiesTaxesFeesLineItems(
            estimatedDutiesAndTaxesForBrand = mapOf(
                brandToken to taxDetails,
                carrierBilledBrandToken to listOf(TaxDetail(amount = vatAmount, taxType = OUTPUT, name = "VAT")),
            ),
            destinationCountry = Country.DEU,
            freeDutiesReasonByBrand = mapOf(brandToken to INSIDER_FREE_DUTIES),
        )

        with(lineItems.single()) {
            assertThat(name).isEqualTo("Est. VAT & fees")
            assertThat(valueMoney).isEqualTo(moneyOf(80_00L, currency))
            assertThat(lineItemMessage?.message).isEqualTo(
                "The carrier will bill you for duties, VAT & fees. Your order may be held until paid.",
            )
            assertThat(lineItemMessage?.ctaModal?.type).isEqualTo(DTF_NON_UPFRONT)
        }
    }

    @Test
    fun `combines the lines for a streamlined retailer outside the streamlined destinations even when the experiment is off`() {
        settingsMutator.writeSingleValue(ENABLE_COMBINED_DTFS_UX_260727, false)
        enrolInStreamlinedDtf()

        val lineItems = addDutiesTaxesFeesLineItems(destinationCountry = Country.CAN)

        assertThat(lineItems.single().lineItemMessage?.ctaModal?.type).isEqualTo(DTF_NON_UPFRONT)
    }

    @Test
    fun `shows the missing RST ID popover with a help article on a Manitoba RST line`() {
        val lineItems = addDutiesTaxesFeesLineItems(
            estimatedTaxDetails = listOf(),
            taxItems = listOf(canadaTaxItem(TaxItem.Type.PST, state = "MB")),
        )

        val rstLine = lineItems.single { it.name == "RST" }
        assertThat(rstLine.tooltipText).isNull()
        with(rstLine.popoverMessage!!) {
            assertThat(message).isEqualTo(
                "You’re being charged RST because we didn’t find a valid RST ID for this shipping address. " +
                    "To add one, go to Settings → Stores → Store location → Add RST.",
            )
            assertThat(ctaText).isEqualTo("Read more")
            assertThat(ctaUrl).contains("/support/articles/360040445971")
            assertThat(hideInCheckout).isFalse()
        }
    }

    @Test
    fun `shows the missing PST ID popover with a help article on a Saskatchewan PST line`() {
        val lineItems = addDutiesTaxesFeesLineItems(
            estimatedTaxDetails = listOf(),
            taxItems = listOf(canadaTaxItem(TaxItem.Type.PST, state = "SK")),
        )

        val pstLine = lineItems.single { it.name == "PST" }
        assertThat(pstLine.tooltipText).isNull()
        with(pstLine.popoverMessage!!) {
            assertThat(message).contains("You’re being charged PST")
            assertThat(message).contains("valid PST ID")
            assertThat(message).contains("Settings → Stores → Store location → Add PST")
            assertThat(ctaText).isEqualTo("Read more")
            assertThat(ctaUrl).contains("/support/articles/360040445971")
            assertThat(hideInCheckout).isFalse()
        }
    }

    @Test
    fun `omits the missing RST ID popover when the RST amount is zero`() {
        val lineItems = addDutiesTaxesFeesLineItems(
            estimatedTaxDetails = listOf(),
            taxItems = listOf(canadaTaxItem(TaxItem.Type.PST, state = "MB", amount = moneyOf(0L, currency))),
        )

        val rstLine = lineItems.single { it.name == "RST" }
        assertThat(rstLine.tooltipText).isNull()
        assertThat(rstLine.popoverMessage).isNull()
    }

    @Test
    fun `omits the missing PST ID popover on GST and HST lines`() {
        val lineItems = addDutiesTaxesFeesLineItems(
            estimatedTaxDetails = listOf(),
            taxItems = listOf(
                canadaTaxItem(TaxItem.Type.GST, state = "AB"),
                canadaTaxItem(TaxItem.Type.HST, state = "ON"),
            ),
        )

        assertThat(lineItems.map { it.name }).contains("GST", "HST").doesNotContain("PST", "RST")
        assertThat(lineItems).noneMatch { it.popoverMessage != null }
    }

    @Test
    fun `omits the missing RST ID popover on side carts`() {
        val lineItems = addDutiesTaxesFeesLineItems(
            estimatedTaxDetails = listOf(),
            taxItems = listOf(canadaTaxItem(TaxItem.Type.PST, state = "MB")),
            isSideCart = true,
        )

        assertThat(lineItems.single { it.name == "RST" }.popoverMessage).isNull()
    }

    @Test
    fun `marks the streamlined and tax lines as loading while keeping their values`() {
        enrolInStreamlinedDtf()

        val lineItems = addDutiesTaxesFeesLineItems(
            estimatedTaxDetails = guaranteedTaxDetails,
            destinationCountry = Country.DEU,
            guaranteedDtfBrandTokens = setOf(brandToken),
            taxItems = listOf(canadaTaxItem(TaxItem.Type.GST, state = "AB")),
            isLoading = true,
        )

        with(lineItems.single { it.name == "Est. duties, VAT & fees" }) {
            assertThat(isLoading).isTrue()
            assertThat(valueMoney).isEqualTo(moneyOf(100_00L, currency))
        }
        assertThat(lineItems.single { it.name == "GST" }.isLoading).isTrue()
    }

    @Test
    fun `does not mark the streamlined line as loading when duties, tax and fees are not loading`() {
        enrolInStreamlinedDtf()

        val lineItems = addDutiesTaxesFeesLineItems(
            estimatedTaxDetails = guaranteedTaxDetails,
            destinationCountry = Country.DEU,
            guaranteedDtfBrandTokens = setOf(brandToken),
            isLoading = false,
        )

        with(lineItems.single()) {
            assertThat(isLoading).isNull()
            assertThat(valueMoney).isEqualTo(moneyOf(100_00L, currency))
        }
    }

    private fun enrolInStreamlinedDtf() {
        guaranteedDtfEligibilityChecker.streamlinedDtfEnabledForRetailer = true
        guaranteedDtfEligibilityChecker.streamlinedEligibleShipToCountryCodes = setOf(Country.DEU.iso3166alpha3.name)
        guaranteedDtfEligibilityChecker.retailerEligibleForUpfrontDtf = true
    }

    private fun addMixedStreamlinedDtfLineItems(): List<OrderSummaryLineItem> {
        return addDutiesTaxesFeesLineItems(
            estimatedDutiesAndTaxesForBrand = mapOf(
                brandToken to guaranteedTaxDetails,
                Token.generate<BRAND>() to dutiesAndFeesTaxDetails,
            ),
            totalBrokerageFees = moneyOf(40_00L, currency),
            destinationCountry = Country.DEU,
            guaranteedDtfBrandTokens = setOf(brandToken),
        )
    }

    private fun addDutiesTaxesFeesLineItems(
        estimatedTaxDetails: List<TaxDetail> = taxDetails,
        estimatedDutiesAndTaxesForBrand: Map<Token<BRAND>, List<TaxDetail>> = mapOf(brandToken to estimatedTaxDetails),
        totalBrokerageFees: FaireMoney = brokerageFees,
        guaranteedDtfBrandTokens: Set<Token<BRAND>> = setOf(),
        destinationCountry: Country? = Country.CAN,
        freeDutiesReason: BrandOrder.FreeDutiesReason? = null,
        freeDutiesReasonByBrand: Map<Token<BRAND>, BrandOrder.FreeDutiesReason?> = mapOf(),
        isSideCart: Boolean = false,
        taxItems: List<CalculatedTaxItem> = listOf(),
        isLoading: Boolean = false,
    ): List<OrderSummaryLineItem> {
        val lineItems = mutableListOf<OrderSummaryLineItem>()
        service.addDutiesTaxesFeesLineItems(
            generalLineItems = lineItems,
            displayCurrency = currency,
            retailer = retailer,
            calculatedOrder = calculatedOrder(
                estimatedDutiesAndTaxesForBrand.keys,
                freeDutiesReason = freeDutiesReason,
                freeDutiesReasonByBrand = freeDutiesReasonByBrand,
                taxItems = taxItems,
            ),
            estimatedDutiesAndTaxesForBrand = estimatedDutiesAndTaxesForBrand,
            totalBrokerageFees = totalBrokerageFees,
            guaranteedDtfBrandTokens = guaranteedDtfBrandTokens,
            destinationCountry = destinationCountry,
            isSideCart = isSideCart,
            isLoading = isLoading,
        )
        return lineItems
    }

    private fun assertCombinedDtfCopy(
        lineItem: OrderSummaryLineItem,
        name: String,
        disclaimer: String,
        modalTitle: String,
        modalItem1Title: String,
        modalItem1Body: String,
    ) {
        assertThat(lineItem.name).isEqualTo(name)
        val lineItemMessage = lineItem.lineItemMessage!!
        assertThat(lineItemMessage.message).isEqualTo(disclaimer)
        val ctaModal = lineItemMessage.ctaModal!!
        assertThat(ctaModal.title).isEqualTo(modalTitle)
        assertThat(ctaModal.modalBodyItems.first().title).isEqualTo(modalItem1Title)
        assertThat(ctaModal.modalBodyItems.first().body).isEqualTo(modalItem1Body)
        assertThat(ctaModal.modalBodyItems.last().body).isEqualTo(disclaimer)
    }

    private fun canadaTaxItem(
        taxType: TaxItem.Type,
        state: String,
        amount: FaireMoney = moneyOf(91L, currency),
    ): CalculatedTaxItem {
        return CalculatedTaxItem(
            taxType = taxType,
            taxableItemType = TaxItem.TaxableItemType.ORDER_ITEM,
            name = taxType.name,
            amount = amount,
            brandAmount = amount,
            taxRate = 0.07,
            country = ISO3166Alpha3.CAN,
            state = state,
        )
    }

    private fun calculatedOrder(
        brandTokens: Set<Token<BRAND>>,
        freeDutiesReason: BrandOrder.FreeDutiesReason?,
        freeDutiesReasonByBrand: Map<Token<BRAND>, BrandOrder.FreeDutiesReason?> = mapOf(),
        taxItems: List<CalculatedTaxItem> = listOf(),
    ): CalculatedOrder {
        return CalculatedOrder(
            retailerToken = retailerToken,
            retailerCurrency = currency,
            brandOrdersGroups = brandTokens.associateWith { brandToken ->
                val brandFreeDutiesReason = if (brandToken in freeDutiesReasonByBrand) {
                    freeDutiesReasonByBrand.getValue(brandToken)
                } else {
                    freeDutiesReason
                }
                CalculatedBrandOrdersGroup(
                    retailerToken = retailerToken,
                    retailerCurrency = currency,
                    brandToken = brandToken,
                    brandName = "Brand",
                    brandOrders = listOf(calculatedBrandOrder(brandToken, brandFreeDutiesReason, taxItems)),
                    appliedBrandPromos = listOf(),
                    rawShippingEstimates = mapOf(),
                    freeDutiesReason = brandFreeDutiesReason,
                )
            },
        )
    }

    private fun calculatedBrandOrder(
        brandToken: Token<BRAND>,
        freeDutiesReason: BrandOrder.FreeDutiesReason?,
        taxItems: List<CalculatedTaxItem>,
    ): CalculatedBrandOrder {
        return CalculatedBrandOrder(
            retailerToken = retailerToken,
            brandToken = brandToken,
            brandName = "Brand",
            items = listOf(),
            retailerCurrency = currency,
            brandCurrency = currency,
            brandToRetailerExchangeRate = CurrencyConversionRate(
                fromCurrency = currency.code,
                toCurrency = currency.code,
                rate = 1.0,
            ),
            isPreorder = false,
            shippingWindow = null,
            freeDutiesReason = freeDutiesReason,
            freeShippingReason = null,
            evaluatedOrderLevelDiscounts = listOf(),
            taxItems = taxItems,
            retailerBalance = moneyOf(0L, currency),
            shipments = listOf(),
        )
    }
}
