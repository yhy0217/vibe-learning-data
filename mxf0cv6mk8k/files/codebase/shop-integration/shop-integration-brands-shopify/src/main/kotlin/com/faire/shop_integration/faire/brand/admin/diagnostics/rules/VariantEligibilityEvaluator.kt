package com.faire.shop_integration.faire.brand.admin.diagnostics.rules

import com.faire.shop_integration.AdminShopifyProductDiagnosticsResponse.DiagnosticCheck
import com.faire.shop_integration.AdminShopifyProductDiagnosticsResponse.SyncFailureImpact
import com.faire.shop_integration.faire.brand.admin.diagnostics.engine.DiagnosticChecks
import com.faire.shop_integration.faire.brand.admin.diagnostics.engine.DiagnosticContext
import com.faire.shop_integration.faire.brand.admin.diagnostics.engine.DiagnosticSection
import com.faire.shop_integration.faire.brand.admin.diagnostics.sections.DiagnosticSections
import com.faire.shop_integration.faire.brand.admin.diagnostics.sections.ShopifyVariantSnapshot
import com.faire.shop_integration.faire.brand.sync.variant_import.FaireProductOptionVariationMatcher
import com.faire.shop_integration.shopify_sales_channel.BrandPosProductOptionValidator.ValidationError
import org.joda.time.Duration

private const val IMPORT_ELIGIBILITY_WINDOW_DAYS = 30L
private const val ELIGIBILITY_REF = "BrandPosProductOptionImportEligibilityChecker"

internal data class VariantEligibility(
    val check: DiagnosticCheck,
    val eligible: Boolean?,
    val matched: Boolean,
)

internal object VariantEligibilityEvaluator {
    val REQUIRED_SECTIONS: Array<DiagnosticSection<*>> = arrayOf(
        DiagnosticSections.BRAND_LINKS,
        DiagnosticSections.SHOPIFY_PRODUCT,
        DiagnosticSections.PRODUCT_MATCHES,
        DiagnosticSections.LIVE_CATALOG,
        DiagnosticSections.VARIANT_IMPORT_VERDICTS,
    )

    fun evaluate(context: DiagnosticContext): List<VariantEligibility> {
        val focusedOptionId = context.subject.focusedOptionId
        return context[DiagnosticSections.SHOPIFY_PRODUCT].variants
            .filter { focusedOptionId == null || it.id == focusedOptionId }
            .map { variant -> crossCheckWithLiveChecker(context, variant, evaluateVariant(context, variant)) }
    }

    private fun crossCheckWithLiveChecker(
        context: DiagnosticContext,
        variant: ShopifyVariantSnapshot,
        row: VariantEligibility,
    ): VariantEligibility {
        val liveVerdict = context[DiagnosticSections.VARIANT_IMPORT_VERDICTS].liveEligibilityByOptionId[variant.id]
        if (row.eligible == null || row.matched || liveVerdict == null || liveVerdict == row.eligible) {
            return row
        }
        return VariantEligibility(
            check = DiagnosticChecks.cannotVerify(
                id = row.check.id.orEmpty(),
                rule = row.check.rule.orEmpty(),
                evidence = row.check.evidence + "Live eligibility checker says eligible = $liveVerdict",
                note = "This diagnostic and the live eligibility checker disagree; refer to eng.",
                codeReference = ELIGIBILITY_REF,
                guidanceKey = "option_row",
            ),
            eligible = null,
            matched = false,
        )
    }

    private fun evaluateVariant(context: DiagnosticContext, variant: ShopifyVariantSnapshot): VariantEligibility {
        val id = "option_${variant.id}"
        val rule = "Shopify variant ${variant.label} can be imported or updated"
        val baseEvidence = listOf("Variant ${variant.label} (Shopify id ${variant.externalId})")

        fun failed(guidanceKey: String, impact: SyncFailureImpact, evidence: String) = VariantEligibility(
            check = DiagnosticChecks.fail(
                id = id,
                rule = rule,
                impact = impact,
                evidence = baseEvidence + evidence,
                codeReference = ELIGIBILITY_REF,
                guidanceKey = guidanceKey,
            ),
            eligible = false,
            matched = false,
        )

        fun unknown(check: DiagnosticCheck) = VariantEligibility(check = check, eligible = null, matched = false)

        if (variant.deleted) {
            return failed("option_not_deleted", SyncFailureImpact.SILENT_SKIP, "Variant is deleted")
        }

        val matches = context[DiagnosticSections.PRODUCT_MATCHES]
        val matchedFaireOption = matches.matchedFaireOptionsByPosOptionId[variant.id]
        if (matchedFaireOption != null) {
            return VariantEligibility(
                check = DiagnosticChecks.pass(
                    id = id,
                    rule = rule,
                    evidence = baseEvidence +
                        "Linked to Faire variant ${matchedFaireOption.token}; only its variations are updated",
                    codeReference = ELIGIBILITY_REF,
                    guidanceKey = "option_matched",
                ),
                eligible = true,
                matched = true,
            )
        }

        val activeBrandLink = context[DiagnosticSections.BRAND_LINKS].activeBrandLink
        val validationErrors = variant.validationErrors
        if (activeBrandLink == null || validationErrors == null) {
            return unknown(DiagnosticChecks.needsActiveBrandLink(id, rule, ELIGIBILITY_REF))
        }

        val prices = variant.undeletedPrices.map { "${it.priceMinor} ${it.currencyCode}" }
        when {
            ValidationError.MISSING_PRICE in validationErrors ->
                return failed("option_has_price", SyncFailureImpact.SILENT_SKIP, "No price rows")
            ValidationError.NON_POSITIVE_PRICE in validationErrors ->
                return failed("option_prices_positive", SyncFailureImpact.SILENT_SKIP, "Prices (minor units): ${prices.joinToString()}")
            ValidationError.CURRENCY_MISMATCH in validationErrors ->
                return failed(
                    "option_currency",
                    SyncFailureImpact.SILENT_SKIP,
                    "Prices: ${prices.joinToString()}; allowed currencies: USD, ${activeBrandLink.shopCurrency.code}",
                )
        }

        val importFlag = matches.importFlagsByOptionId[variant.id]
        if (importFlag?.wasMatchedAfterLastMadeAvailable == true) {
            return failed(
                "option_not_matched_since_available",
                SyncFailureImpact.IMPORT_PAUSED,
                "linked_to_faire = true, last written ${importFlag.updatedAt}",
            )
        }

        val cutoff = context.evaluatedAt.minus(Duration.standardDays(IMPORT_ELIGIBILITY_WINDOW_DAYS))
        if (variant.lastMadeAvailableAt < cutoff) {
            return failed(
                "option_made_available_recently",
                SyncFailureImpact.SILENT_SKIP,
                "Last made available ${variant.lastMadeAvailableAt} (window is $IMPORT_ELIGIBILITY_WINDOW_DAYS days)",
            )
        }

        val liveFaireProduct = context[DiagnosticSections.LIVE_CATALOG].productOrNull(matches.singleMatchedFaireProductToken)
            ?: return unknown(
                DiagnosticChecks.cannotVerify(
                    id = id,
                    rule = rule,
                    evidence = baseEvidence + "Needs exactly one linked Faire product, loaded from the catalog service",
                    codeReference = ELIGIBILITY_REF,
                    guidanceKey = "no_unmatched_faire_twin",
                ),
            )

        val hasNoTwin = FaireProductOptionVariationMatcher.hasNoUnmatchedFaireOptionWithTheSameVariations(
            posVariations = variant.variations.toSet(),
            internalFaireProduct = liveFaireProduct,
            matchedFaireBrandProductOptionTokens = matches.matchedFaireOptionTokens,
        )
        if (!hasNoTwin) {
            return failed(
                "no_unmatched_faire_twin",
                SyncFailureImpact.SILENT_SKIP,
                "Variations: ${variant.variations.joinToString { "${it.name}=${it.value_}" }}",
            )
        }

        return VariantEligibility(
            check = DiagnosticChecks.pass(
                id = id,
                rule = rule,
                evidence = baseEvidence + "Eligible to be created on Faire",
                codeReference = ELIGIBILITY_REF,
                guidanceKey = "option_row",
            ),
            eligible = true,
            matched = false,
        )
    }
}
