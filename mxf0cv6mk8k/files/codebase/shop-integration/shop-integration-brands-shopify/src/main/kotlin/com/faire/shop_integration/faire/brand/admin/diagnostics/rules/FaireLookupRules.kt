package com.faire.shop_integration.faire.brand.admin.diagnostics.rules

import com.faire.shop_integration.AdminShopifyProductDiagnosticsResponse.DiagnosticCheck
import com.faire.shop_integration.AdminShopifyProductDiagnosticsResponse.SyncFailureImpact
import com.faire.shop_integration.BrandProductOptionMatchDetails.BrandMatchSource.AUTOMATIC_BY_OPTION_IMPORT
import com.faire.shop_integration.BrandProductOptionMatchDetails.MatchStatus
import com.faire.shop_integration.faire.brand.admin.diagnostics.engine.DiagnosticChecks
import com.faire.shop_integration.faire.brand.admin.diagnostics.engine.DiagnosticContext
import com.faire.shop_integration.faire.brand.admin.diagnostics.engine.SingleCheckRule
import com.faire.shop_integration.faire.brand.admin.diagnostics.engine.SyncStageKey
import com.faire.shop_integration.faire.brand.admin.diagnostics.sections.DiagnosticSections

private const val LISTENER_REF = "BrandPosProductOptionImportHibernateListener.handleOption"
private const val MATCHED_TO_ONE_ID = "faire_matched_to_one_pos_product"
private const val MATCHED_TO_ONE_RULE = "Faire product is linked to exactly one Shopify product"
private const val OPTION_MATCHED_ID = "faire_option_matched"
private const val OPTION_MATCHED_RULE = "A Shopify variant is linked to this Faire variant"

internal object FaireBrandHasActiveLinkRule : SingleCheckRule(
    SyncStageKey.FAIRE_SIDE_TRIGGERS,
    DiagnosticSections.FAIRE_PRODUCT_LINKS,
) {
    override fun check(context: DiagnosticContext): DiagnosticCheck {
        val activeBrandLinkCount = context[DiagnosticSections.FAIRE_PRODUCT_LINKS].activeBrandLinkCount
        return DiagnosticChecks.check(
            id = "faire_brand_has_active_link",
            rule = "Brand has an active Shopify link",
            failed = activeBrandLinkCount == 0,
            impact = SyncFailureImpact.SILENT_SKIP,
            evidence = listOf("$activeBrandLinkCount active brand links"),
            codeReference = LISTENER_REF,
        )
    }
}

internal object FaireProductMatchedToOnePosProductRule : SingleCheckRule(
    SyncStageKey.FAIRE_SIDE_TRIGGERS,
    DiagnosticSections.FAIRE_PRODUCT_LINKS,
) {
    override fun check(context: DiagnosticContext): DiagnosticCheck {
        val faireProductToken = context.subject.faireProductToken
        val matchedPosProductIds = context[DiagnosticSections.FAIRE_PRODUCT_LINKS].matchedPosProductIds
            ?: return DiagnosticChecks.needsActiveBrandLink(MATCHED_TO_ONE_ID, MATCHED_TO_ONE_RULE, LISTENER_REF)
        if (matchedPosProductIds.size == 1) {
            return DiagnosticChecks.pass(
                id = MATCHED_TO_ONE_ID,
                rule = MATCHED_TO_ONE_RULE,
                evidence = listOf(
                    "Faire product $faireProductToken is linked to Shopify product id ${matchedPosProductIds.single()}",
                ),
                codeReference = LISTENER_REF,
            )
        }
        return DiagnosticChecks.fail(
            id = MATCHED_TO_ONE_ID,
            rule = MATCHED_TO_ONE_RULE,
            impact = SyncFailureImpact.SILENT_SKIP,
            evidence = listOf(
                "Faire product $faireProductToken is linked to ${matchedPosProductIds.size} Shopify products" +
                    matchedPosProductIds.takeIf { it.isNotEmpty() }?.joinToString(prefix = ": ").orEmpty(),
            ),
            note = "Faire-side edits only start a variant import when exactly one Shopify product is linked.",
            codeReference = LISTENER_REF,
            guidanceKey = if (matchedPosProductIds.isEmpty()) "$MATCHED_TO_ONE_ID:none" else "$MATCHED_TO_ONE_ID:several",
        )
    }
}

internal object FaireOptionMatchedRule : SingleCheckRule(SyncStageKey.MATCH_STATE, DiagnosticSections.FAIRE_OPTION_LINKS) {
    override fun check(context: DiagnosticContext): DiagnosticCheck {
        val matches = context[DiagnosticSections.FAIRE_OPTION_LINKS].matches
            ?: return DiagnosticChecks.needsActiveBrandLink(OPTION_MATCHED_ID, OPTION_MATCHED_RULE)
        return DiagnosticChecks.check(
            id = OPTION_MATCHED_ID,
            rule = OPTION_MATCHED_RULE,
            failed = matches.none { it.status == MatchStatus.MATCHED },
            impact = SyncFailureImpact.SILENT_SKIP,
            evidence = matches
                .map { "Shopify variant ${it.posOptionExternalId ?: "deleted"}: ${it.status} (${it.source})" }
                .ifEmpty { listOf("No link rows for Faire variant ${context.subject.faireOptionToken}") },
            codeReference = "BrandProductOptionMatchQueries.findByFaireOptionTokens",
        )
    }
}

internal object FaireOptionImportFlagRule : SingleCheckRule(
    SyncStageKey.MATCH_STATE,
    DiagnosticSections.FAIRE_OPTION_LINKS,
) {
    override fun check(context: DiagnosticContext): DiagnosticCheck {
        val links = context[DiagnosticSections.FAIRE_OPTION_LINKS]
        return DiagnosticChecks.pass(
            id = "option_import_flag",
            rule = "Variant import flag (informational)",
            evidence = listOf(
                links.importFlag?.let {
                    "linked_to_faire = ${it.wasMatchedAfterLastMadeAvailable}, last written ${it.updatedAt}"
                } ?: "No import flag stored",
            ),
            codeReference = "DbBrandPosProductOptionImportMetadata",
        )
    }

    override fun appliesTo(context: DiagnosticContext): Boolean =
        context[DiagnosticSections.FAIRE_OPTION_LINKS].matches != null
}

internal object MatchNotFromOptionImportRule : SingleCheckRule(
    SyncStageKey.MATCH_STATE,
    DiagnosticSections.FAIRE_OPTION_LINKS,
) {
    override fun check(context: DiagnosticContext): DiagnosticCheck {
        val latestMatch = context[DiagnosticSections.FAIRE_OPTION_LINKS].matches.orEmpty().maxByOrNull { it.updatedAt }
        val latestIsFromOptionImport = latestMatch?.source == AUTOMATIC_BY_OPTION_IMPORT
        return DiagnosticChecks.check(
            id = "match_not_from_option_import",
            rule = "Latest link wasn't made by the variant importer itself",
            failed = latestIsFromOptionImport,
            impact = SyncFailureImpact.SILENT_SKIP,
            evidence = listOf("Latest link source: ${latestMatch?.source ?: "none"}"),
            note = if (latestIsFromOptionImport) {
                "By design: the importer never re-triggers itself for its own links."
            } else {
                null
            },
            codeReference = "BrandPosProductOptionImportMatchListener.shouldPublishJob",
        )
    }

    override fun appliesTo(context: DiagnosticContext): Boolean =
        context[DiagnosticSections.FAIRE_OPTION_LINKS].matches != null
}
