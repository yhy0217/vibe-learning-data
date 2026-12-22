package com.faire.shop_integration.faire.brand.admin.diagnostics

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.FaireMoney
import com.faire.retailers.internal_service.InternalProduct
import com.faire.retailers.internal_service.InternalProductOption
import com.faire.shop_integration.AdminShopifyProductDiagnosticsResponse.DiagnosticCheckStatus
import com.faire.shop_integration.AdminShopifyProductDiagnosticsResponse.PriceComparison.Result
import com.faire.shop_integration.AdminShopifyProductDiagnosticsResponse.SyncFailureImpact
import com.faire.shop_integration.faire.brand.admin.diagnostics.rules.PriceCaseDivisorRule
import com.faire.shop_integration.faire.brand.admin.diagnostics.rules.PriceCompareAtRule
import com.faire.shop_integration.faire.brand.admin.diagnostics.rules.PriceComparisonEvaluator
import com.faire.shop_integration.faire.brand.admin.diagnostics.rules.PriceComparisonRule
import com.faire.shop_integration.faire.brand.admin.diagnostics.rules.PriceOneSourceOfTruthRule
import com.faire.shop_integration.faire.brand.admin.diagnostics.rules.PriceOngoingBehaviourRule
import com.faire.shop_integration.faire.brand.admin.diagnostics.rules.PriceSupportedCurrencyRule
import com.faire.shop_integration.faire.brand.admin.diagnostics.rules.PriceSyncOnRule
import com.faire.shop_integration.faire.brand.admin.diagnostics.sections.CurrencyPrice
import com.faire.shop_integration.faire.brand.admin.diagnostics.sections.DiagnosticSections
import com.faire.shop_integration.faire.brand.admin.diagnostics.sections.FaireOptionFacts
import com.faire.shop_integration.faire.brand.admin.diagnostics.sections.InventoryStateSnapshot
import com.faire.shop_integration.faire.brand.admin.diagnostics.sections.LiveCatalogSnapshot
import com.faire.shop_integration.faire.brand.admin.diagnostics.sections.PriceComputation
import com.faire.shop_integration.faire.brand.admin.diagnostics.sections.PriceExpectationSnapshot
import com.faire.shop_integration.faire.brand.admin.diagnostics.sections.SyncSettingsSnapshot
import com.faire.shop_integration.link.brand.DbBrandLink.OngoingPriceSyncBehavior
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BRAND_SHOPIFY_ADMIN)
internal class PriceSyncRulesTest {
    private val faireProductToken: Token<PRODUCT> = Token.generate()
    private val faireOption = DiagnosticFixtures.faireOption(productToken = faireProductToken)

    @Test
    fun `price sync off skips pushes and notes the brand-wide repush`() {
        val check = PriceSyncOnRule.check(DiagnosticFixtures.syncContext(settings = DiagnosticFixtures.syncSettings(pushPrices = false)))

        assertThat(check.status).isEqualTo(DiagnosticCheckStatus.FAIL)
        assertThat(check.impact).isEqualTo(SyncFailureImpact.PRICE_SKIPPED)
        assertThat(check.note).contains("repush all prices")
    }

    @Test
    fun `price percentages need one source of truth`() {
        fun check(retail: Long, wholesale: Long) = PriceOneSourceOfTruthRule.check(
            DiagnosticFixtures.syncContext(
                settings = DiagnosticFixtures.syncSettings(retailPricePercentage = retail, wholesalePricePercentage = wholesale),
            ),
        )

        assertThat(check(100, 50).status).isEqualTo(DiagnosticCheckStatus.PASS)
        assertThat(check(100, 100).note).isEqualTo("Both are 100, so retail is the source of truth.")
        assertThat(check(200, 100).note).isEqualTo("Wholesale is the source of truth.")
        with(check(90, 45)) {
            assertThat(status).isEqualTo(DiagnosticCheckStatus.FAIL)
            assertThat(impact).isEqualTo(SyncFailureImpact.PRICE_SKIPPED)
            assertThat(note).contains("aborts without retrying")
        }
    }

    @Test
    fun `ongoing behaviour explains the margin tolerance and the SOT-only ratio range`() {
        val preserve = PriceOngoingBehaviourRule.check(DiagnosticFixtures.syncContext())
        val sotOnly = PriceOngoingBehaviourRule.check(
            DiagnosticFixtures.syncContext(
                settings = DiagnosticFixtures.syncSettings(ongoingPriceSyncBehavior = OngoingPriceSyncBehavior.SOT_ONLY_SYNCING),
            ),
        )

        assertThat(preserve.note).contains("within 0.5 percentage points")
        assertThat(sotOnly.note).contains("1.25 to 10.0 times")
    }

    @Test
    fun `an option whose only price is in an unsupported currency fails`() {
        val context = DiagnosticFixtures.syncContext(
            faireOption = faireOption,
            syncFields = DiagnosticFixtures.syncFields(
                DiagnosticFixtures.variantSyncFields(1, prices = listOf(DiagnosticFixtures.shopifyPrice(currencyCode = "JPY"))),
            ),
            priceExpectation = PriceExpectationSnapshot.Loaded(
                listOf(DiagnosticFixtures.priceExpectation(1, expected = PriceComputation.Computed(listOf()))),
            ),
        )

        val check = PriceSupportedCurrencyRule.check(context)

        assertThat(check.status).isEqualTo(DiagnosticCheckStatus.FAIL)
        assertThat(check.evidence.first()).isEqualTo("Red1: JPY · nothing to convert")
    }

    @Test
    fun `compare-at never fails and says which price is the base`() {
        val context = DiagnosticFixtures.syncContext(
            syncFields = DiagnosticFixtures.syncFields(
                DiagnosticFixtures.variantSyncFields(
                    1,
                    prices = listOf(DiagnosticFixtures.shopifyPrice(priceMinor = 5_000, regularPriceMinor = 4_000, compareAtPriceMinor = 5_000)),
                ),
            ),
        )
        val wholesaleSot = DiagnosticFixtures.syncSettings(retailPricePercentage = 200, wholesalePricePercentage = 100)

        val retailCheck = PriceCompareAtRule.check(context)
        val wholesaleCheck = PriceCompareAtRule.check(context.withSection(DiagnosticSections.SYNC_SETTINGS, wholesaleSot))

        assertThat(retailCheck.status).isEqualTo(DiagnosticCheckStatus.PASS)
        assertThat(retailCheck.evidence.single()).isEqualTo("Red1: compare-at USD 50.00 above USD 40.00 · stored price is the compare-at")
        assertThat(retailCheck.note).doesNotContain("earlier setting")
        assertThat(wholesaleCheck.status).isEqualTo(DiagnosticCheckStatus.PASS)
        assertThat(wholesaleCheck.note).contains("ignored", "earlier setting")
    }

    @Test
    fun `case divisor notes a divisor above one`() {
        val state = InventoryStateSnapshot(listOf(DiagnosticFixtures.inventoryOption(1, caseSize = 12)))

        val check = PriceCaseDivisorRule.check(DiagnosticFixtures.syncContext(faireOption, inventoryState = state))

        assertThat(check.status).isEqualTo(DiagnosticCheckStatus.PASS)
        assertThat(check.note).contains("divided by the case size")
    }

    @Test
    fun `an option whose Faire price matches the settings passes`() {
        val checks = PriceComparisonRule.evaluate(contextWithFairePrice(CurrencyPrice("USD", 2_000, 4_000)))

        with(checks.single()) {
            assertThat(id).isEqualTo("price_option_1")
            assertThat(status).isEqualTo(DiagnosticCheckStatus.PASS)
            assertThat(guidanceKey).isEqualTo("price_option_row")
        }
    }

    @Test
    fun `a differing Faire price fails with the per-currency evidence and what a push would do`() {
        val context = contextWithFairePrice(CurrencyPrice("USD", 2_000, 4_000), expectedWholesale = 1_800)

        with(PriceComparisonRule.evaluate(context).single()) {
            assertThat(status).isEqualTo(DiagnosticCheckStatus.FAIL)
            assertThat(impact).isEqualTo(SyncFailureImpact.PRICE_DIFFERS)
            assertThat(evidence).containsExactly(
                "USD expected: wholesale USD 18.00 · retail USD 40.00",
                "USD on Faire now: wholesale USD 20.00 · retail USD 40.00",
            )
            assertThat(note).contains("Faire wholesale is 50.0% of retail. Settings say 50%.")
            assertThat(note).contains("A push would set wholesale USD 18.00 and retail USD 40.00.")
        }
    }

    @Test
    fun `under SOT-only syncing only the source-of-truth price is compared`() {
        val context = contextWithFairePrice(
            CurrencyPrice("USD", 2_000, 4_000),
            expectedWholesale = 1_800,
            settings = DiagnosticFixtures.syncSettings(ongoingPriceSyncBehavior = OngoingPriceSyncBehavior.SOT_ONLY_SYNCING),
        )

        val comparison = PriceComparisonEvaluator.evaluate(context).single()

        assertThat(comparison.result).isEqualTo(Result.MATCH)
        assertThat(comparison.notes.single()).contains("Only the retail price is compared")
    }

    @Test
    fun `regional prices and unavailable Faire prices can't be compared`() {
        val regional = contextWithFairePrice(CurrencyPrice("USD", 2_000, 4_000), CurrencyPrice("USD", 2_100, 4_200))
        val unavailable = contextWithFairePrice(CurrencyPrice("USD", 2_000, 4_000))
            .withSection(
                DiagnosticSections.LIVE_CATALOG,
                LiveCatalogSnapshot.Unavailable("Catalog service call failed: boom"),
            )

        val regionalCheck = PriceComparisonRule.evaluate(regional).single()
        val unavailableCheck = PriceComparisonRule.evaluate(unavailable).single()

        assertThat(regionalCheck.status).isEqualTo(DiagnosticCheckStatus.CANNOT_VERIFY)
        assertThat(regionalCheck.guidanceKey).isEqualTo("price_option_row:unknown")
        assertThat(regionalCheck.note).contains("regional prices")
        assertThat(unavailableCheck.status).isEqualTo(DiagnosticCheckStatus.CANNOT_VERIFY)
    }

    @Test
    fun `a price that converts to nothing can't be compared`() {
        val context = contextWithFairePrice(CurrencyPrice("USD", 2_000, 4_000))
            .withSection(
                DiagnosticSections.PRICE_EXPECTATION,
                PriceExpectationSnapshot.Loaded(
                    listOf(DiagnosticFixtures.priceExpectation(1, expected = PriceComputation.Computed(listOf()))),
                ),
            )

        val comparison = PriceComparisonEvaluator.evaluate(context).single()

        assertThat(comparison.result).isEqualTo(Result.CANNOT_VERIFY)
        assertThat(PriceComparisonEvaluator.toProto(comparison).note).contains("zero or less")
    }

    private fun contextWithFairePrice(
        vararg fairePrices: CurrencyPrice,
        expectedWholesale: Long = 2_000,
        settings: SyncSettingsSnapshot =
            DiagnosticFixtures.syncSettings(),
    ) = DiagnosticFixtures.syncContext(
        faireOption = faireOption,
        settings = settings,
        priceExpectation = PriceExpectationSnapshot.Loaded(
            listOf(
                DiagnosticFixtures.priceExpectation(
                    1,
                    expected = PriceComputation.Computed(listOf(CurrencyPrice("USD", expectedWholesale, 4_000))),
                ),
            ),
        ),
        liveCatalog = LiveCatalogSnapshot.Loaded(mapOf(faireProductToken to liveProduct(faireOption, fairePrices.toList()))),
    )

    private fun liveProduct(option: FaireOptionFacts, prices: List<CurrencyPrice>) = InternalProduct(
        token = option.productToken.id,
        options = listOf(
            InternalProductOption(
                token = option.token.id,
                prices = prices.map {
                    InternalProductOption.Price(
                        wholesalePrice = FaireMoney(amountCents = it.wholesaleMinor, currency = it.currencyCode),
                        retailPrice = FaireMoney(amountCents = it.retailMinor, currency = it.currencyCode),
                    )
                },
            ),
        ),
    )
}
