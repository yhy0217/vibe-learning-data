package com.faire.shop_integration.faire.brand.admin.diagnostics.rules

import com.faire.common.mapToSet
import com.faire.shop_integration.AdminShopifyProductDiagnosticsResponse.DiagnosticCheck
import com.faire.shop_integration.AdminShopifyProductDiagnosticsResponse.SyncFailureImpact
import com.faire.shop_integration.faire.brand.admin.diagnostics.engine.DiagnosticChecks
import com.faire.shop_integration.faire.brand.admin.diagnostics.engine.DiagnosticContext
import com.faire.shop_integration.faire.brand.admin.diagnostics.engine.SingleCheckRule
import com.faire.shop_integration.faire.brand.admin.diagnostics.engine.SyncStageKey
import com.faire.shop_integration.faire.brand.admin.diagnostics.sections.DiagnosticSections
import com.faire.shop_integration.faire.brand.admin.diagnostics.sections.PriceComputation
import com.faire.shop_integration.faire.brand.admin.diagnostics.sections.PriceExpectationSnapshot
import com.faire.shop_integration.link.brand.DbBrandLink.OngoingPriceSyncBehavior

private const val PRICE_PUSHER_REF = "FaireBrandPricePusherJob.kt"
private const val PRICE_CONVERTER_REF = "ShopifyToFaireProductPriceConverter.kt"

internal object PriceLinkReadyRule : SingleCheckRule(SyncStageKey.PRICE_SETUP, *SyncRuleSupport.LINK_READY_SECTIONS) {
    override fun check(context: DiagnosticContext): DiagnosticCheck =
        SyncRuleSupport.linkReady(context, "price_link_ready", SyncFailureImpact.PRICE_SKIPPED)
}

internal object PriceSyncOnRule : SingleCheckRule(SyncStageKey.PRICE_SETUP, DiagnosticSections.SYNC_SETTINGS) {
    override fun check(context: DiagnosticContext): DiagnosticCheck {
        val pushPrices = context[DiagnosticSections.SYNC_SETTINGS].pushPrices
        return DiagnosticChecks.check(
            id = "price_sync_on",
            rule = "Price sync is on",
            failed = !pushPrices,
            impact = SyncFailureImpact.PRICE_SKIPPED,
            evidence = listOf("push_prices = $pushPrices"),
            note = "A brand-wide \"repush all prices\" ignores this switch.",
            codeReference = "$PRICE_PUSHER_REF:180",
        )
    }
}

internal object PriceOneSourceOfTruthRule : SingleCheckRule(SyncStageKey.PRICE_SETUP, DiagnosticSections.SYNC_SETTINGS) {
    override fun check(context: DiagnosticContext): DiagnosticCheck {
        val id = "price_one_source_of_truth"
        val rule = "Price conversion has one source of truth"
        val codeReference = "BrandLinkSettingsCRUDService.kt:175-178"
        val settings = context[DiagnosticSections.SYNC_SETTINGS]
        val retailIsSot = settings.retailIsSourceOfTruth
        val wholesaleIsSot = settings.wholesaleIsSourceOfTruth
        val evidence = listOf(
            "retail_price_percentage = ${settings.retailPricePercentage}",
            "wholesale_price_percentage = ${settings.wholesalePricePercentage}",
        )
        if (!settings.hasOneSourceOfTruth) {
            return DiagnosticChecks.fail(
                id = id,
                rule = rule,
                impact = SyncFailureImpact.PRICE_SKIPPED,
                evidence = evidence,
                note = "Neither percentage is 100. When it keeps a Faire margin, the pusher aborts without retrying.",
                codeReference = codeReference,
            )
        }
        return DiagnosticChecks.pass(
            id = id,
            rule = rule,
            evidence = evidence,
            note = when {
                retailIsSot && wholesaleIsSot -> "Both are 100, so retail is the source of truth."
                retailIsSot -> "Retail is the source of truth."
                else -> "Wholesale is the source of truth."
            },
            codeReference = codeReference,
        )
    }
}

internal object PriceOngoingBehaviourRule : SingleCheckRule(SyncStageKey.PRICE_SETUP, DiagnosticSections.SYNC_SETTINGS) {
    override fun check(context: DiagnosticContext): DiagnosticCheck {
        val settings = context[DiagnosticSections.SYNC_SETTINGS]
        val tolerance = settings.priceMarginTolerance.stripTrailingZeros().toPlainString()
        val marginNote = "A push keeps the Faire-side margin unless it is within $tolerance percentage points of the " +
            "settings, then it snaps back to the settings."
        return DiagnosticChecks.pass(
            id = "price_ongoing_behaviour",
            rule = "Ongoing price behaviour",
            evidence = listOf("ongoing_price_sync_behavior = ${settings.ongoingPriceSyncBehavior}"),
            note = when (settings.ongoingPriceSyncBehavior) {
                OngoingPriceSyncBehavior.PRESERVE_MARGIN_SYNCING -> marginNote
                OngoingPriceSyncBehavior.SOT_ONLY_SYNCING ->
                    "$marginNote Only the source-of-truth price is sent; the existing other price is kept while " +
                        "retail is ${settings.minRetailToWholesaleRatio} to ${settings.maxRetailToWholesaleRatio} times " +
                        "wholesale, and recomputed outside that range."
            },
            codeReference = "$PRICE_PUSHER_REF:194",
        )
    }
}

internal object PriceOptionsMatchedRule : SingleCheckRule(SyncStageKey.PRICE_SETUP, *SyncRuleSupport.OPTIONS_MATCHED_SECTIONS) {
    override fun check(context: DiagnosticContext): DiagnosticCheck = SyncRuleSupport.optionsMatched(
        context = context,
        id = "price_options_matched",
        impact = SyncFailureImpact.PRICE_SKIPPED,
        codeReference = "$PRICE_PUSHER_REF:204-216",
    )
}

internal object PriceSupportedCurrencyRule : SingleCheckRule(
    SyncStageKey.PRICE_SETUP,
    DiagnosticSections.SHOPIFY_PRODUCT,
    DiagnosticSections.SHOPIFY_SYNC_FIELDS,
    DiagnosticSections.PRICE_EXPECTATION,
) {
    override fun check(context: DiagnosticContext): DiagnosticCheck {
        val id = "price_supported_currency"
        val rule = "Prices are in a supported currency"
        val codeReference = "$PRICE_CONVERTER_REF:151-158"
        val expectation = context[DiagnosticSections.PRICE_EXPECTATION] as? PriceExpectationSnapshot.Loaded
            ?: return DiagnosticChecks.cannotVerify(
                id = id,
                rule = rule,
                evidence = listOf((context[DiagnosticSections.PRICE_EXPECTATION] as PriceExpectationSnapshot.Unavailable).reason),
                codeReference = codeReference,
                guidanceKey = PriceComparisonEvaluator.PRICE_OPTION_ROW_UNKNOWN,
            )
        val syncFields = context[DiagnosticSections.SHOPIFY_SYNC_FIELDS].variantsById
        val product = context[DiagnosticSections.SHOPIFY_PRODUCT]
        val supportedCurrencyCodes = product.supportedShopCurrencies.mapToSet { it.name }
        val labels = product.variants.associate { it.id to it.label }
        val rows = expectation.options.map { option ->
            val currencies = syncFields[option.posOptionId]?.prices.orEmpty().filterNot { it.deleted }.map { it.currencyCode }
            val supported = currencies.filter { it in supportedCurrencyCodes }
            val convertsToSomething = (option.expected as? PriceComputation.Computed)?.prices?.isNotEmpty() == true
            OptionCurrencies(
                label = labels[option.posOptionId] ?: option.posOptionId.toString(),
                currencies = currencies,
                convertible = supported.isNotEmpty() || convertsToSomething,
            )
        }
        val unsupported = rows.filterNot { it.convertible }
        return DiagnosticChecks.check(
            id = id,
            rule = rule,
            failed = unsupported.isNotEmpty(),
            impact = SyncFailureImpact.PRICE_SKIPPED,
            evidence = rows.map { row ->
                "${row.label}: ${DiagnosticEvidence.joinOrNone(row.currencies)}" +
                    if (row.convertible) "" else " · nothing to convert"
            } + "Supported: ${supportedCurrencyCodes.sorted().joinToString()}",
            note = "Without a supported price, the legacy price is used only on a USD shop."
                .takeIf { unsupported.isNotEmpty() },
            codeReference = codeReference,
        )
    }
}

internal object PriceCompareAtRule : SingleCheckRule(
    SyncStageKey.PRICE_SETUP,
    DiagnosticSections.SYNC_SETTINGS,
    DiagnosticSections.SHOPIFY_SYNC_FIELDS,
    DiagnosticSections.PRODUCT_MATCHES,
) {
    override fun check(context: DiagnosticContext): DiagnosticCheck {
        val retailIsSot = context[DiagnosticSections.SYNC_SETTINGS].retailIsSourceOfTruth
        val matchedIds = context[DiagnosticSections.PRODUCT_MATCHES].matchedFaireOptionsByPosOptionId.keys
        val rows = context[DiagnosticSections.SHOPIFY_SYNC_FIELDS].variants
            .filter { it.posOptionId in matchedIds }
            .flatMap { variant -> variant.prices.filterNot { it.deleted }.map { variant.label to it } }
        val compareAtAbovePrice = rows.filter { (_, price) ->
            val compareAt = price.compareAtPriceMinor
            val regular = price.regularPriceMinor
            compareAt != null && regular != null && compareAt > regular
        }
        val pickedUnderEarlierSetting = compareAtAbovePrice.any { (_, price) -> price.baseIsCompareAt != retailIsSot }
        val notes = listOfNotNull(
            if (retailIsSot) {
                "Retail is the source of truth, so a compare-at price above the price is the base."
            } else {
                "Wholesale is the source of truth, so compare-at prices are ignored."
            },
            "Some stored prices were picked under an earlier setting; the next product pull picks them again."
                .takeIf { pickedUnderEarlierSetting },
        )
        return DiagnosticChecks.pass(
            id = "price_compare_at",
            rule = "Compare-at price",
            evidence = compareAtAbovePrice.map { (label, price) ->
                "$label: compare-at ${SyncRuleSupport.formatMoney(checkNotNull(price.compareAtPriceMinor), price.currencyCode)} " +
                    "above ${SyncRuleSupport.formatMoney(checkNotNull(price.regularPriceMinor), price.currencyCode)}" +
                    if (price.baseIsCompareAt) " · stored price is the compare-at" else ""
            }.ifEmpty { listOf("No option has a compare-at price above its price") },
            note = notes.joinToString(" "),
            codeReference = "ShopifyPosEntityUpdater.kt:1131-1142",
        )
    }
}

internal object PriceCaseDivisorRule : SingleCheckRule(SyncStageKey.PRICE_SETUP, DiagnosticSections.INVENTORY_STATE) {
    override fun check(context: DiagnosticContext): DiagnosticCheck {
        val options = context[DiagnosticSections.INVENTORY_STATE].options
        return DiagnosticChecks.pass(
            id = "price_case_divisor",
            rule = "Case-size divisor",
            evidence = options.map { "${it.label}: divisor ${it.caseSize}" },
            note = "Shopify prices are per case here, so they are divided by the case size before conversion, rounding up."
                .takeIf { options.any { it.caseSize > 1 } },
            codeReference = "$PRICE_PUSHER_REF:218-222",
        )
    }
}

private data class OptionCurrencies(
    val label: String,
    val currencies: List<String>,
    val convertible: Boolean,
)
