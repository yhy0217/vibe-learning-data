package com.faire.shop_integration.faire.brand.admin.diagnostics.rules

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.persistence.Id
import com.faire.shop_integration.AdminShopifyProductDiagnosticsResponse.DiagnosticCheck
import com.faire.shop_integration.AdminShopifyProductDiagnosticsResponse.PriceComparison
import com.faire.shop_integration.AdminShopifyProductDiagnosticsResponse.PriceComparison.Result
import com.faire.shop_integration.AdminShopifyProductDiagnosticsResponse.SyncFailureImpact
import com.faire.shop_integration.faire.brand.admin.diagnostics.engine.DiagnosticChecks
import com.faire.shop_integration.faire.brand.admin.diagnostics.engine.DiagnosticContext
import com.faire.shop_integration.faire.brand.admin.diagnostics.engine.DiagnosticRule
import com.faire.shop_integration.faire.brand.admin.diagnostics.engine.DiagnosticSection
import com.faire.shop_integration.faire.brand.admin.diagnostics.engine.SyncStageKey
import com.faire.shop_integration.faire.brand.admin.diagnostics.sections.CurrencyPrice
import com.faire.shop_integration.faire.brand.admin.diagnostics.sections.DiagnosticSections
import com.faire.shop_integration.faire.brand.admin.diagnostics.sections.LiveCatalogSnapshot
import com.faire.shop_integration.faire.brand.admin.diagnostics.sections.OptionPriceExpectation
import com.faire.shop_integration.faire.brand.admin.diagnostics.sections.PriceComputation
import com.faire.shop_integration.faire.brand.admin.diagnostics.sections.PriceExpectationSnapshot
import com.faire.shop_integration.faire.brand.admin.diagnostics.sections.ShopifyPriceFacts
import com.faire.shop_integration.faire.brand.admin.diagnostics.sections.SyncSettingsSnapshot
import com.faire.shop_integration.link.brand.DbBrandLink.OngoingPriceSyncBehavior
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductOption
import java.util.Locale

private const val PRICE_OPTION_ROW = "price_option_row"
private const val PRICE_PUSHER_REF = "FaireBrandPricePusherJob.kt:224-249"

internal data class OptionPriceComparison(
    val posOptionId: Id<DbPosProductOption>,
    val label: String,
    val shopifyVariantId: String,
    val faireOptionToken: Token<PRODUCT_OPTION>,
    val faireOptionName: String?,
    val result: Result,
    val notes: List<String>,
    val shopifyPrice: ShopifyPriceFacts?,
    val rows: List<PriceComparison.CurrencyRow>,
    val evidence: List<String>,
)

/**
 * Compares, per matched option, the Faire prices the settings alone produce with Faire's prices now, and says what an
 * ongoing push would do about a difference. Under SOT_ONLY_SYNCING only the source-of-truth price is compared,
 * because that is the only one a push sends.
 */
internal object PriceComparisonEvaluator {
    const val PRICE_OPTION_ROW_UNKNOWN = "price_option_row:unknown"

    val REQUIRED_SECTIONS: Array<DiagnosticSection<*>> = arrayOf(
        DiagnosticSections.BRAND_LINKS,
        DiagnosticSections.SHOPIFY_PRODUCT,
        DiagnosticSections.PRODUCT_MATCHES,
        DiagnosticSections.SYNC_SETTINGS,
        DiagnosticSections.SHOPIFY_SYNC_FIELDS,
        DiagnosticSections.PRICE_EXPECTATION,
        DiagnosticSections.LIVE_CATALOG,
    )

    fun evaluate(context: DiagnosticContext): List<OptionPriceComparison> {
        val settings = context[DiagnosticSections.SYNC_SETTINGS]
        val matchedByPosOptionId = context[DiagnosticSections.PRODUCT_MATCHES].matchedFaireOptionsByPosOptionId
        val expectationsByPosOptionId = (context[DiagnosticSections.PRICE_EXPECTATION] as? PriceExpectationSnapshot.Loaded)
            ?.options
            ?.associateBy { it.posOptionId }
        val unavailableReason = (context[DiagnosticSections.PRICE_EXPECTATION] as? PriceExpectationSnapshot.Unavailable)?.reason
        val syncFields = context[DiagnosticSections.SHOPIFY_SYNC_FIELDS].variantsById
        val shopCurrency = context[DiagnosticSections.BRAND_LINKS].activeBrandLink?.shopCurrency?.code

        return context[DiagnosticSections.SHOPIFY_PRODUCT].undeletedVariants
            .filter { it.id in matchedByPosOptionId }
            .map { variant ->
                val faireOption = matchedByPosOptionId.getValue(variant.id)
                val livePrices = livePricesByCurrency(context, faireOption.productToken, faireOption.token)
                val base = OptionPriceComparison(
                    posOptionId = variant.id,
                    label = variant.label,
                    shopifyVariantId = variant.externalId,
                    faireOptionToken = faireOption.token,
                    faireOptionName = faireOption.name,
                    result = Result.CANNOT_VERIFY,
                    notes = listOf(),
                    shopifyPrice = syncFields[variant.id]?.prices
                        ?.filterNot { it.deleted }
                        ?.let { prices -> prices.firstOrNull { it.currencyCode == shopCurrency } ?: prices.firstOrNull() },
                    rows = listOf(),
                    evidence = listOf(),
                )
                val expectation = expectationsByPosOptionId?.get(variant.id)
                when {
                    !settings.hasOneSourceOfTruth -> base.copy(notes = listOf("The price settings have no source of truth."))
                    expectation == null ->
                        base.copy(notes = listOf(unavailableReason ?: "The price dry run didn't cover this option."))
                    else -> compare(base, settings, expectation, livePrices)
                }
            }
    }

    fun toProto(comparison: OptionPriceComparison): PriceComparison = PriceComparison(
        faireOptionToken = comparison.faireOptionToken.id,
        optionName = comparison.faireOptionName ?: comparison.label,
        shopifyVariantId = comparison.shopifyVariantId,
        result = comparison.result,
        note = comparison.notes.joinToString(" ").ifEmpty { null },
        shopifyPriceMinor = comparison.shopifyPrice?.priceMinor,
        currencyCode = comparison.shopifyPrice?.currencyCode,
        compareAtPriceMinor = comparison.shopifyPrice?.compareAtPriceMinor,
        baseIsCompareAt = comparison.shopifyPrice?.baseIsCompareAt,
        currencyRows = comparison.rows,
    )

    private fun compare(
        base: OptionPriceComparison,
        settings: SyncSettingsSnapshot,
        expectation: OptionPriceExpectation,
        livePrices: LivePrices,
    ): OptionPriceComparison {
        val expected = when (val computation = expectation.expected) {
            is PriceComputation.Failed -> return base.copy(notes = listOf("The price dry run failed: ${computation.reason}"))
            is PriceComputation.Computed -> computation.prices
        }
        if (expected.isEmpty()) {
            return base.copy(notes = listOf("The Shopify price converts to no Faire price (zero or less, or no supported currency)."))
        }
        val nowByCurrency = when (livePrices) {
            is LivePrices.Unavailable -> return base.copy(
                notes = listOf(livePrices.reason),
                rows = expected.map { row(it, now = null, result = Result.CANNOT_VERIFY) },
            )
            is LivePrices.Loaded -> livePrices.pricesByCurrency
        }
        val retailIsSot = settings.retailIsSourceOfTruth
        val sotOnly = settings.ongoingPriceSyncBehavior == OngoingPriceSyncBehavior.SOT_ONLY_SYNCING
        val notes = mutableListOf<String>()
        val evidence = mutableListOf<String>()
        val rows = expected.map { expectedPrice ->
            val currency = expectedPrice.currencyCode
            val now = nowByCurrency[currency].orEmpty().distinct()
            evidence += "$currency expected: wholesale ${money(expectedPrice.wholesaleMinor, currency)} · " +
                "retail ${money(expectedPrice.retailMinor, currency)}"
            evidence += "$currency on Faire now: " + when (now.size) {
                0 -> "no price"
                1 -> "wholesale ${money(now.single().wholesaleMinor, currency)} · retail ${money(now.single().retailMinor, currency)}"
                else -> "${now.size} different prices"
            }
            when {
                now.size > 1 -> {
                    notes += "Faire holds ${now.size} different $currency prices (regional prices), so this can't be compared."
                    row(expectedPrice, now = null, result = Result.CANNOT_VERIFY)
                }
                now.isEmpty() -> {
                    notes += "Faire has no $currency price. " + pushOutcome(settings, expectation, currency, now = null)
                    row(expectedPrice, now = null, result = Result.DIFFERS)
                }
                matches(expectedPrice, now.single(), sotOnly, retailIsSot) -> row(expectedPrice, now = now.single(), result = Result.MATCH)
                else -> {
                    notes += marginNote(now.single(), settings, retailIsSot) + " " +
                        pushOutcome(settings, expectation, currency, now.single())
                    row(expectedPrice, now = now.single(), result = Result.DIFFERS)
                }
            }
        }
        val result = when {
            rows.any { it.result == Result.CANNOT_VERIFY } -> Result.CANNOT_VERIFY
            rows.any { it.result == Result.DIFFERS } -> Result.DIFFERS
            else -> Result.MATCH
        }
        if (sotOnly) {
            notes += "Only the ${if (retailIsSot) "retail" else "wholesale"} price is compared, because SOT_ONLY_SYNCING " +
                "sends only the source-of-truth price."
        }
        return base.copy(result = result, notes = notes, rows = rows, evidence = evidence)
    }

    private fun matches(expected: CurrencyPrice, now: CurrencyPrice, sotOnly: Boolean, retailIsSot: Boolean): Boolean =
        when {
            !sotOnly -> expected == now
            retailIsSot -> expected.retailMinor == now.retailMinor
            else -> expected.wholesaleMinor == now.wholesaleMinor
        }

    private fun pushOutcome(
        settings: SyncSettingsSnapshot,
        expectation: OptionPriceExpectation,
        currency: String,
        now: CurrencyPrice?,
    ): String {
        if (!settings.pushPrices) {
            return "Price sync is off, so no push runs."
        }
        val pushed = when (val push = expectation.push) {
            is PriceComputation.Failed -> return "A push would fail: ${push.reason}"
            is PriceComputation.Computed -> push.prices.firstOrNull { it.currencyCode == currency }
        }
        return when {
            pushed == null -> "A push would send nothing in $currency."
            pushed == now -> "A push would leave it, because ${settings.ongoingPriceSyncBehavior} keeps the Faire-side prices."
            else -> "A push would set wholesale ${money(pushed.wholesaleMinor, currency)} and " +
                "retail ${money(pushed.retailMinor, currency)}."
        }
    }

    private fun marginNote(now: CurrencyPrice, settings: SyncSettingsSnapshot, retailIsSot: Boolean): String {
        if (now.retailMinor <= 0 || now.wholesaleMinor <= 0) {
            return "Faire's price is zero."
        }
        return if (retailIsSot) {
            "Faire wholesale is ${percent(now.wholesaleMinor, now.retailMinor)} of retail. " +
                "Settings say ${settings.wholesalePricePercentage}%."
        } else {
            "Faire retail is ${percent(now.retailMinor, now.wholesaleMinor)} of wholesale. " +
                "Settings say ${settings.retailPricePercentage}%."
        }
    }

    private fun row(expected: CurrencyPrice, now: CurrencyPrice?, result: Result) = PriceComparison.CurrencyRow(
        currencyCode = expected.currencyCode,
        expectedWholesaleMinor = expected.wholesaleMinor,
        expectedRetailMinor = expected.retailMinor,
        nowWholesaleMinor = now?.wholesaleMinor,
        nowRetailMinor = now?.retailMinor,
        result = result,
    )

    private fun livePricesByCurrency(
        context: DiagnosticContext,
        productToken: Token<PRODUCT>,
        optionToken: Token<PRODUCT_OPTION>,
    ): LivePrices {
        val liveCatalog = context[DiagnosticSections.LIVE_CATALOG]
        if (liveCatalog is LiveCatalogSnapshot.Unavailable) {
            return LivePrices.Unavailable("Faire prices are unavailable: ${liveCatalog.reason}")
        }
        val option = liveCatalog.productOrNull(productToken)?.options?.firstOrNull { it.token == optionToken.id }
            ?: return LivePrices.Unavailable("The catalog service didn't return this option.")
        return LivePrices.Loaded(option.prices.mapNotNull { CurrencyPrice.from(it) }.groupBy { it.currencyCode })
    }

    private fun money(minor: Long, currency: String): String = SyncRuleSupport.formatMoney(minor, currency)

    private fun percent(part: Long, whole: Long): String = String.format(Locale.ROOT, "%.1f%%", part * 100.0 / whole)

    private sealed interface LivePrices {
        data class Loaded(val pricesByCurrency: Map<String, List<CurrencyPrice>>) : LivePrices

        data class Unavailable(val reason: String) : LivePrices
    }
}

internal object PriceComparisonRule : DiagnosticRule(SyncStageKey.PRICE_COMPARISON, *PriceComparisonEvaluator.REQUIRED_SECTIONS) {
    override fun evaluate(context: DiagnosticContext): List<DiagnosticCheck> =
        PriceComparisonEvaluator.evaluate(context).map { comparison -> toCheck(comparison) }

    private fun toCheck(comparison: OptionPriceComparison): DiagnosticCheck {
        val id = "price_option_${comparison.posOptionId}"
        val rule = "Faire price for ${comparison.label} matches the price settings"
        val note = comparison.notes.joinToString(" ").ifEmpty { null }
        return when (comparison.result) {
            Result.MATCH -> DiagnosticChecks.pass(
                id = id,
                rule = rule,
                evidence = comparison.evidence,
                note = note,
                codeReference = PRICE_PUSHER_REF,
                guidanceKey = PRICE_OPTION_ROW,
            )
            Result.DIFFERS -> DiagnosticChecks.fail(
                id = id,
                rule = rule,
                impact = SyncFailureImpact.PRICE_DIFFERS,
                evidence = comparison.evidence,
                note = note,
                codeReference = PRICE_PUSHER_REF,
                guidanceKey = PRICE_OPTION_ROW,
            )
            Result.CANNOT_VERIFY, Result.RESULT_UNKNOWN -> DiagnosticChecks.cannotVerify(
                id = id,
                rule = rule,
                evidence = comparison.evidence,
                note = note,
                codeReference = PRICE_PUSHER_REF,
                guidanceKey = PriceComparisonEvaluator.PRICE_OPTION_ROW_UNKNOWN,
            )
        }
    }
}
