package com.faire.shop_integration.faire.brand.admin.diagnostics.rules

import com.faire.product.GlobalTradeItemNumber
import com.faire.shop_integration.AdminShopifyProductDiagnosticsResponse.DiagnosticCheck
import com.faire.shop_integration.AdminShopifyProductDiagnosticsResponse.SyncFailureImpact
import com.faire.shop_integration.converters.ShopifyGtinConversion
import com.faire.shop_integration.converters.classifyShopifyGtin
import com.faire.shop_integration.faire.brand.admin.diagnostics.engine.DiagnosticChecks
import com.faire.shop_integration.faire.brand.admin.diagnostics.engine.DiagnosticContext
import com.faire.shop_integration.faire.brand.admin.diagnostics.engine.DiagnosticRule
import com.faire.shop_integration.faire.brand.admin.diagnostics.engine.SingleCheckRule
import com.faire.shop_integration.faire.brand.admin.diagnostics.engine.SyncStageKey
import com.faire.shop_integration.faire.brand.admin.diagnostics.sections.DiagnosticSections
import com.faire.shop_integration.faire.brand.sync.content_sync.ContentSyncField

private const val CONTENT_SETTINGS_REF = "DbBrandLinkContentSyncExtensions.kt"
private const val JOB_VALIDATION_REF = "ShopifySyncJobValidationHelper.kt"
private const val NOT_STORED_GUIDANCE_NOTE = "Content sync stores no change set, webhook payload or catalogs result."

private val PUSH_COLUMNS = mapOf(
    ContentSyncField.NAME to "push_names",
    ContentSyncField.DESCRIPTION to "push_descriptions",
    ContentSyncField.IMAGES to "push_images",
    ContentSyncField.SKU to "push_sku",
    ContentSyncField.UPC to "push_upc",
    ContentSyncField.HARMONIZED_SYSTEM_CODE to "push_harmonized_system_code",
    ContentSyncField.WEIGHT to "push_weight",
    ContentSyncField.COUNTRY_OF_ORIGIN to "push_country_of_origin",
)

internal object ContentReleaseGateRule : SingleCheckRule(
    SyncStageKey.CONTENT_SYNC,
    DiagnosticSections.BRAND_LINKS,
    DiagnosticSections.SYNC_SETTINGS,
) {
    override fun check(context: DiagnosticContext): DiagnosticCheck {
        val isReleased = checkNotNull(context[DiagnosticSections.BRAND_LINKS].isReleased) {
            "The sync settings section applies only with one active brand link"
        }
        return DiagnosticChecks.check(
            id = "content_release_gate",
            rule = "Brand is on the V2 Sales Channel",
            failed = !isReleased,
            impact = SyncFailureImpact.CONTENT_NOT_SENT,
            evidence = listOf("Release status (database flags and settings): ${if (isReleased) "released" else "not released"}"),
            codeReference = "BaseContentSyncValidator.kt:57-59",
            guidanceKey = "release_gate",
        )
    }
}

internal object ContentLinkReadyRule : SingleCheckRule(SyncStageKey.CONTENT_SYNC, *SyncRuleSupport.LINK_READY_SECTIONS) {
    override fun check(context: DiagnosticContext): DiagnosticCheck =
        SyncRuleSupport.linkReady(context, "content_link_ready", SyncFailureImpact.CONTENT_NOT_SENT)
}

internal object ContentMasterOnRule : SingleCheckRule(SyncStageKey.CONTENT_SYNC, DiagnosticSections.SYNC_SETTINGS) {
    override fun check(context: DiagnosticContext): DiagnosticCheck {
        val masterEnabled = context[DiagnosticSections.SYNC_SETTINGS].contentSyncMasterEnabled
        return DiagnosticChecks.check(
            id = "content_master_on",
            rule = "Content sync is on for the brand",
            failed = !masterEnabled,
            impact = SyncFailureImpact.CONTENT_NOT_SENT,
            evidence = listOf("content_sync_master_enabled = $masterEnabled"),
            codeReference = "$CONTENT_SETTINGS_REF:5-8",
        )
    }
}

internal object ContentOneFaireProductRule : SingleCheckRule(
    SyncStageKey.CONTENT_SYNC,
    DiagnosticSections.SHOPIFY_PRODUCT,
    DiagnosticSections.PRODUCT_MATCHES,
    DiagnosticSections.SYNC_SETTINGS,
) {
    override fun check(context: DiagnosticContext): DiagnosticCheck {
        val id = "content_one_faire_product"
        val rule = "Product is matched to one Faire product"
        val faireProductTokens = context[DiagnosticSections.PRODUCT_MATCHES].matchedFaireProductTokens
        val evidence = listOf("Matched Faire products: ${DiagnosticEvidence.joinOrNone(faireProductTokens)}")
        if (faireProductTokens.size != 1) {
            return DiagnosticChecks.fail(
                id = id,
                rule = rule,
                impact = SyncFailureImpact.CONTENT_NOT_SENT,
                evidence = evidence,
                codeReference = "$JOB_VALIDATION_REF:53-79",
                guidanceKey = "$id:several_faire",
            )
        }
        val posProductIds = context[DiagnosticSections.SYNC_SETTINGS].posProductIdsMatchedToFaireProduct.orEmpty()
        val thisProductId = context[DiagnosticSections.SHOPIFY_PRODUCT].id
        val posEvidence = evidence + "Shopify products matched to it: ${DiagnosticEvidence.joinOrNone(posProductIds)}"
        if (posProductIds != setOf(thisProductId)) {
            return DiagnosticChecks.fail(
                id = id,
                rule = rule,
                impact = SyncFailureImpact.CONTENT_NOT_SENT,
                evidence = posEvidence,
                codeReference = "$JOB_VALIDATION_REF:81-110",
                guidanceKey = "$id:several_pos",
            )
        }
        return DiagnosticChecks.pass(id = id, rule = rule, evidence = posEvidence, codeReference = "$JOB_VALIDATION_REF:53-110")
    }
}

internal object ContentProductActiveRule : SingleCheckRule(
    SyncStageKey.CONTENT_SYNC,
    DiagnosticSections.SHOPIFY_PRODUCT,
    DiagnosticSections.SYNC_SETTINGS,
) {
    override fun check(context: DiagnosticContext): DiagnosticCheck {
        val product = context[DiagnosticSections.SHOPIFY_PRODUCT]
        val status = product.shopifyStatus
        return DiagnosticChecks.check(
            id = "content_product_active",
            rule = "Shopify product is active",
            failed = product.deleted || (status != null && !status.equals("active", ignoreCase = true)),
            impact = SyncFailureImpact.CONTENT_NOT_SENT,
            evidence = listOf("deleted = ${product.deleted}", "Shopify status as of last pull: ${status ?: "not recorded"}"),
            note = "A product without a stored status counts as active.".takeIf { status == null },
            codeReference = "BrandPosProductQueries.kt:26-37",
        )
    }
}

internal object ContentFieldOnRule : DiagnosticRule(SyncStageKey.CONTENT_SYNC, DiagnosticSections.SYNC_SETTINGS) {
    override fun evaluate(context: DiagnosticContext): List<DiagnosticCheck> {
        val settings = context[DiagnosticSections.SYNC_SETTINGS]
        val note = listOfNotNull(
            "Content sync is off for the brand, so no field is sent.".takeUnless { settings.contentSyncMasterEnabled },
            "This brand has no per-field controls, so the brand portal flips all eight fields with the master toggle."
                .takeUnless { settings.contentFieldControlsSettingOn },
        ).joinToString(" ").ifEmpty { null }
        return ContentSyncField.entries.map { field ->
            DiagnosticChecks.check(
                id = "content_field_on_${field.name.lowercase()}",
                rule = "This field's sync is on",
                failed = !settings.isContentFieldSent(field),
                impact = SyncFailureImpact.CONTENT_NOT_SENT,
                evidence = listOf(
                    "content_sync_master_enabled = ${settings.contentSyncMasterEnabled}",
                    "${PUSH_COLUMNS.getValue(field)} = ${settings.contentFieldToggles.isEnabled(field)}",
                ),
                note = note,
                codeReference = "$CONTENT_SETTINGS_REF:10-20",
                guidanceKey = "content_field_on",
                contentField = field.name,
            )
        }
    }
}

internal object ContentGtinsValidRule : SingleCheckRule(
    SyncStageKey.CONTENT_SYNC,
    DiagnosticSections.SYNC_SETTINGS,
    DiagnosticSections.SHOPIFY_SYNC_FIELDS,
) {
    override fun check(context: DiagnosticContext): DiagnosticCheck {
        val variants = context[DiagnosticSections.SHOPIFY_SYNC_FIELDS].variants.filterNot { it.deleted }
        val invalid = variants.mapNotNull { variant ->
            (classifyShopifyGtin(variant.upc) as? ShopifyGtinConversion.Invalid)?.let { variant.label to it }
        }
        return DiagnosticChecks.check(
            id = "content_gtins_valid",
            rule = "GTINs are valid",
            failed = invalid.isNotEmpty(),
            impact = SyncFailureImpact.CONTENT_NOT_SENT,
            evidence = invalid.map { (label, gtin) -> "$label: \"${gtin.rawUpc}\" ${describe(gtin.validationError)}" }
                .ifEmpty { listOf("${variants.count { !it.upc.isNullOrBlank() }} of ${variants.size} variants have a barcode; all valid") },
            note = "A blank barcode is sent as empty.".takeIf { variants.any { it.upc.isNullOrBlank() } },
            codeReference = "ShopifyToFaireProductConverter.classifyShopifyGtin",
            contentField = ContentSyncField.UPC.name,
        )
    }

    private fun describe(error: GlobalTradeItemNumber.ValidationError): String = when (error) {
        GlobalTradeItemNumber.ValidationError.INCORRECT_LENGTH -> "must be 8, 12, 13 or 14 digits long"
        GlobalTradeItemNumber.ValidationError.NON_NUMERIC -> "must be entirely numeric"
        GlobalTradeItemNumber.ValidationError.INVALID_CHECK_DIGIT -> "has an invalid check digit"
    }
}

internal object ContentWeightSkipsMissingRule : SingleCheckRule(SyncStageKey.CONTENT_SYNC, DiagnosticSections.SYNC_SETTINGS) {
    override fun check(context: DiagnosticContext): DiagnosticCheck = DiagnosticChecks.pass(
        id = "content_weight_skips_missing",
        rule = "Weight sync skips options missing on Faire",
        evidence = listOf("Datadog: \"Skipping weight sync for option not found on Faire during content sync\""),
        note = "An option that isn't on Faire yet gets no weight until it is.",
        codeReference = "ContentSyncUpdateMaskCalculator.kt:194-201",
        contentField = ContentSyncField.WEIGHT.name,
    )
}

internal object ContentChangeTouchedFieldRule : SingleCheckRule(SyncStageKey.CONTENT_SYNC, DiagnosticSections.SYNC_SETTINGS) {
    override fun check(context: DiagnosticContext): DiagnosticCheck = DiagnosticChecks.cannotVerify(
        id = "content_change_touched_field",
        rule = "Change touched an enabled field",
        evidence = listOf(
            "Datadog: \"No product content changes detected\" means the change touched no enabled field",
        ),
        note = NOT_STORED_GUIDANCE_NOTE,
        codeReference = "BaseContentSyncValidator.kt:64-69",
    )
}

internal object ContentUpdateAcceptedRule : SingleCheckRule(SyncStageKey.CONTENT_SYNC, DiagnosticSections.SYNC_SETTINGS) {
    override fun check(context: DiagnosticContext): DiagnosticCheck = DiagnosticChecks.cannotVerify(
        id = "content_update_accepted",
        rule = "Last update accepted by catalogs",
        evidence = listOf(
            "Datadog: \"Failed to sync product ... to Faire\"",
            "Datadog: \"Skipping invalid Shopify GTIN\"",
        ),
        note = NOT_STORED_GUIDANCE_NOTE,
        codeReference = "ContentSyncUpdateMaskCalculator.kt:131-136, 170-190",
    )
}
