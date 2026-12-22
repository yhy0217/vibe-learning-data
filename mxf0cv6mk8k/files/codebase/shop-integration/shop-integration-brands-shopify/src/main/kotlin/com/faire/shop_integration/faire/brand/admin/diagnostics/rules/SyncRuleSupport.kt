package com.faire.shop_integration.faire.brand.admin.diagnostics.rules

import com.faire.persistence.Id
import com.faire.proto.data.PosIntegrationSource.SHOPIFY_SALES_CHANNEL_BRAND
import com.faire.shop_integration.AdminShopifyProductDiagnosticsResponse.DiagnosticCheck
import com.faire.shop_integration.AdminShopifyProductDiagnosticsResponse.SyncFailureImpact
import com.faire.shop_integration.BrandLinkSummary.IntegrationOnboardingStage.PREFERENCES_SAVED
import com.faire.shop_integration.faire.brand.admin.diagnostics.engine.DiagnosticChecks
import com.faire.shop_integration.faire.brand.admin.diagnostics.engine.DiagnosticContext
import com.faire.shop_integration.faire.brand.admin.diagnostics.engine.DiagnosticSection
import com.faire.shop_integration.faire.brand.admin.diagnostics.sections.DiagnosticSections
import com.faire.shop_integration.faire.brand.admin.diagnostics.sections.OptionMatchFacts
import com.faire.shop_integration.faire.brand.admin.diagnostics.sections.ShopifyVariantSnapshot
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductOption
import java.math.BigDecimal
import java.math.RoundingMode

private const val SYNC_JOB_VALIDATION_REF = "ShopifySyncJobValidationHelper.kt:48-56"

/**
 * Checks the sync jobs share: they start with ShopifySyncJobValidationHelper.validateBrandLinkFromBrandLinkToken,
 * and push only matched options.
 */
internal object SyncRuleSupport {
    val LINK_READY_SECTIONS: Array<DiagnosticSection<*>> = arrayOf(
        DiagnosticSections.BRAND_LINKS,
        DiagnosticSections.SHOPIFY_PRODUCT,
        DiagnosticSections.SYNC_SETTINGS,
    )

    val OPTIONS_MATCHED_SECTIONS: Array<DiagnosticSection<*>> = arrayOf(
        DiagnosticSections.SHOPIFY_PRODUCT,
        DiagnosticSections.PRODUCT_MATCHES,
        DiagnosticSections.SYNC_SETTINGS,
    )

    /**
     * The sync sections apply only with one active brand link, so this fails only for setup or the link's source,
     * reusing the guidance of the bulk import checks for the same condition.
     */
    fun linkReady(context: DiagnosticContext, id: String, impact: SyncFailureImpact): DiagnosticCheck {
        val rule = "Shopify link is active"
        val brandLink = checkNotNull(context[DiagnosticSections.BRAND_LINKS].activeBrandLink) {
            "The sync settings section applies only with one active brand link"
        }
        val posSource = context[DiagnosticSections.SHOPIFY_PRODUCT].posSource
        val evidence = listOf(
            "link_state = ${brandLink.linkState}",
            "integration_onboarding_stage = ${brandLink.integrationOnboardingStage}",
            "pos_source = $posSource",
        )
        val failedGuidanceKey = when {
            brandLink.integrationOnboardingStage != PREFERENCES_SAVED -> "onboarding_stage"
            posSource != SHOPIFY_SALES_CHANNEL_BRAND -> "pos_link_source"
            else -> null
        }
        return DiagnosticChecks.check(
            id = id,
            rule = rule,
            failed = failedGuidanceKey != null,
            impact = impact,
            evidence = evidence,
            codeReference = SYNC_JOB_VALIDATION_REF,
            guidanceKey = failedGuidanceKey ?: "active_brand_link",
        )
    }

    fun optionsMatched(
        context: DiagnosticContext,
        id: String,
        impact: SyncFailureImpact,
        codeReference: String,
    ): DiagnosticCheck {
        val variants = context[DiagnosticSections.SHOPIFY_PRODUCT].undeletedVariants
        val matchedIds = context[DiagnosticSections.PRODUCT_MATCHES].matchedFaireOptionsByPosOptionId.keys
        val unmatched = variants.filterNot { it.id in matchedIds }
        val matchesByPosOptionId = context[DiagnosticSections.PRODUCT_MATCHES].matches.groupBy { it.posOptionId }
        return DiagnosticChecks.check(
            id = id,
            rule = "Options are matched",
            failed = unmatched.isNotEmpty(),
            impact = impact,
            evidence = listOf("${variants.size - unmatched.size} of ${variants.size} options MATCHED") +
                unmatched.map { variant -> "${variant.label}: ${matchStatus(matchesByPosOptionId, variant)}" },
            codeReference = codeReference,
        )
    }

    fun formatMoney(minor: Long, currencyCode: String): String =
        "$currencyCode ${BigDecimal.valueOf(minor).movePointLeft(2).setScale(2, RoundingMode.UNNECESSARY)}"

    private fun matchStatus(
        matchesByPosOptionId: Map<Id<DbPosProductOption>?, List<OptionMatchFacts>>,
        variant: ShopifyVariantSnapshot,
    ): String = matchesByPosOptionId[variant.id].orEmpty()
        .map { it.status }
        .distinct()
        .joinToString()
        .ifEmpty { "no match" }
}
