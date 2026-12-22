package com.faire.shop_integration.faire.brand.admin.diagnostics.rules

import com.faire.proto.data.Product.LifecycleState.SOFT_DELETED
import com.faire.shop_integration.AdminShopifyProductDiagnosticsResponse.DiagnosticCheck
import com.faire.shop_integration.AdminShopifyProductDiagnosticsResponse.SyncFailureImpact
import com.faire.shop_integration.faire.brand.admin.diagnostics.engine.DiagnosticChecks
import com.faire.shop_integration.faire.brand.admin.diagnostics.engine.DiagnosticContext
import com.faire.shop_integration.faire.brand.admin.diagnostics.engine.SingleCheckRule
import com.faire.shop_integration.faire.brand.admin.diagnostics.engine.SyncStageKey
import com.faire.shop_integration.faire.brand.admin.diagnostics.sections.DiagnosticSections
import com.faire.shop_integration.faire.brand.admin.diagnostics.sections.LiveCatalogSnapshot
import com.faire.shop_integration.syncpos.common.persistence.DbPosImageV2

private const val CREATE_JOB_REF = "CreateFaireBrandProductJobHandler"

internal object ImportAsConfiguredRule : SingleCheckRule(SyncStageKey.AUTO_CREATION, DiagnosticSections.BRAND_LINKS) {
    override fun check(context: DiagnosticContext): DiagnosticCheck {
        val id = "auto_import_as_configured"
        val rule = "Brand chose how to import products to Faire"
        val activeBrandLink = context[DiagnosticSections.BRAND_LINKS].activeBrandLink
            ?: return DiagnosticChecks.needsActiveBrandLink(id, rule)
        return DiagnosticChecks.check(
            id = id,
            rule = rule,
            failed = activeBrandLink.importProductsToFaireAs == null,
            impact = SyncFailureImpact.SILENT_SKIP,
            evidence = listOf("import_products_to_faire_as = ${activeBrandLink.importProductsToFaireAs ?: "not set"}"),
            codeReference = CREATE_JOB_REF,
        )
    }
}

internal object ImagesReadyRule : SingleCheckRule(SyncStageKey.AUTO_CREATION, DiagnosticSections.SHOPIFY_PRODUCT) {
    override fun check(context: DiagnosticContext): DiagnosticCheck {
        val images = context[DiagnosticSections.SHOPIFY_PRODUCT].allImages
        val notReadyCount = images.count { it.status == DbPosImageV2.Status.NOT_READY }
        return DiagnosticChecks.check(
            id = "auto_images_ready",
            rule = "Every product and variant image has finished processing",
            failed = notReadyCount > 0,
            impact = SyncFailureImpact.RETRIES,
            evidence = listOf("$notReadyCount of ${images.size} images are NOT_READY"),
            codeReference = "$CREATE_JOB_REF.hasNotReadyImages",
        )
    }
}

internal object FaireDeletionReplicatedRule : SingleCheckRule(SyncStageKey.AUTO_CREATION, DiagnosticSections.LIVE_CATALOG) {
    override fun check(context: DiagnosticContext): DiagnosticCheck {
        val id = "auto_faire_deletion_replicated"
        val rule = "No linked Faire product is waiting for its deletion to replicate"
        return when (val live = context[DiagnosticSections.LIVE_CATALOG]) {
            is LiveCatalogSnapshot.Unavailable -> DiagnosticChecks.cannotVerify(id, rule, listOf(live.reason))
            is LiveCatalogSnapshot.Loaded -> {
                val deleted = live.productsByToken.values.filter { it.lifecycleState == SOFT_DELETED }
                DiagnosticChecks.check(
                    id = id,
                    rule = rule,
                    failed = deleted.isNotEmpty(),
                    impact = SyncFailureImpact.RETRIES,
                    evidence = deleted.map { "Faire product ${it.token} is SOFT_DELETED in the catalog service" }
                        .ifEmpty { listOf("${live.productsByToken.size} linked Faire products, none deleted") },
                    codeReference = "FaireProductSoftDeletionDetector.anySoftDeleted",
                )
            }
        }
    }
}
