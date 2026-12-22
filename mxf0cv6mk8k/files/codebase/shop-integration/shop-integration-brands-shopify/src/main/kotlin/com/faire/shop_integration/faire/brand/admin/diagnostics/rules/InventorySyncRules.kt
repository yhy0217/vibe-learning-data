package com.faire.shop_integration.faire.brand.admin.diagnostics.rules

import com.faire.shop_integration.AdminShopifyProductDiagnosticsResponse.DiagnosticCheck
import com.faire.shop_integration.AdminShopifyProductDiagnosticsResponse.SyncFailureImpact
import com.faire.shop_integration.PosLocationInventorySyncMode.SELECTED_LOCATIONS
import com.faire.shop_integration.faire.brand.admin.diagnostics.engine.DiagnosticChecks
import com.faire.shop_integration.faire.brand.admin.diagnostics.engine.DiagnosticContext
import com.faire.shop_integration.faire.brand.admin.diagnostics.engine.SingleCheckRule
import com.faire.shop_integration.faire.brand.admin.diagnostics.engine.SyncStageKey
import com.faire.shop_integration.faire.brand.admin.diagnostics.sections.DiagnosticSections
import com.faire.shop_integration.faire.brand.sync.inventory.SyncedPosLocationResolver
import com.faire.shop_integration.link.brand.UntrackedInventoryHandling

private const val INVENTORY_UPDATER_REF = "FaireBrandInventoryUpdater.kt"

internal object InventoryLinkReadyRule : SingleCheckRule(SyncStageKey.INVENTORY_SETUP, *SyncRuleSupport.LINK_READY_SECTIONS) {
    override fun check(context: DiagnosticContext): DiagnosticCheck =
        SyncRuleSupport.linkReady(context, "inventory_link_ready", SyncFailureImpact.INVENTORY_SKIPPED)
}

internal object InventorySyncOnRule : SingleCheckRule(SyncStageKey.INVENTORY_SETUP, DiagnosticSections.SYNC_SETTINGS) {
    override fun check(context: DiagnosticContext): DiagnosticCheck {
        val enabled = context[DiagnosticSections.SYNC_SETTINGS].inventorySyncEnabled
        return DiagnosticChecks.check(
            id = "inventory_sync_on",
            rule = "Inventory sync is on",
            failed = !enabled,
            impact = SyncFailureImpact.INVENTORY_SKIPPED,
            evidence = listOf("inventory_sync_enabled = $enabled"),
            codeReference = "$INVENTORY_UPDATER_REF:72-86",
        )
    }
}

internal object InventorySyncedLocationsRule : SingleCheckRule(
    SyncStageKey.INVENTORY_SETUP,
    DiagnosticSections.BRAND_LINKS,
    DiagnosticSections.SYNC_SETTINGS,
) {
    override fun check(context: DiagnosticContext): DiagnosticCheck {
        val id = "inventory_synced_locations"
        val rule = "Synced locations"
        val codeReference = "SyncedPosLocationResolver.kt:15-26"
        val settings = context[DiagnosticSections.SYNC_SETTINGS]
        val brandLinkToken = checkNotNull(context[DiagnosticSections.BRAND_LINKS].activeBrandLink).token
        val syncedLocationIds = try {
            SyncedPosLocationResolver.resolve(
                inventorySyncMode = settings.inventorySyncMode,
                brandLinkToken = brandLinkToken,
                selectedLocations = {
                    settings.selectedLocations.map { SyncedPosLocationResolver.SelectedLocation(it.externalId, it.active) }
                },
                activeLocationExternalIds = { settings.activeLocationExternalIds },
            )
        } catch (e: IllegalStateException) {
            return DiagnosticChecks.cannotVerify(
                id = id,
                rule = rule,
                evidence = listOf("inventory_sync_mode = ${settings.inventorySyncMode}"),
                note = "The inventory push throws for this mode, so no stock is pushed.",
                codeReference = codeReference,
            )
        }
        val evidence = if (settings.inventorySyncMode == SELECTED_LOCATIONS) {
            listOf(
                "SELECTED · ${syncedLocationIds.size} of ${settings.selectedLocations.size} locations active",
            ) + settings.selectedLocations.map { "${it.name ?: it.externalId}: ${if (it.active) "active" else "inactive"}" }
        } else {
            listOf("${settings.inventorySyncMode} · ${syncedLocationIds.size} active locations")
        }
        if (syncedLocationIds.isEmpty()) {
            return DiagnosticChecks.fail(
                id = id,
                rule = rule,
                impact = SyncFailureImpact.INVENTORY_SKIPPED,
                evidence = evidence,
                note = "With no synced location, Faire is told zero stock for every tracked option.",
                codeReference = codeReference,
            )
        }
        return DiagnosticChecks.pass(
            id = id,
            rule = rule,
            evidence = evidence,
            note = "All and active locations both sum only the active locations."
                .takeUnless { settings.inventorySyncMode == SELECTED_LOCATIONS },
            codeReference = codeReference,
        )
    }
}

internal object InventoryOptionsMatchedRule : SingleCheckRule(
    SyncStageKey.INVENTORY_SETUP,
    *SyncRuleSupport.OPTIONS_MATCHED_SECTIONS,
) {
    override fun check(context: DiagnosticContext): DiagnosticCheck = SyncRuleSupport.optionsMatched(
        context = context,
        id = "inventory_options_matched",
        impact = SyncFailureImpact.INVENTORY_SKIPPED,
        codeReference = "$INVENTORY_UPDATER_REF:386",
    )
}

internal object InventoryTrackingRule : SingleCheckRule(
    SyncStageKey.INVENTORY_SETUP,
    DiagnosticSections.SYNC_SETTINGS,
    DiagnosticSections.INVENTORY_STATE,
) {
    override fun check(context: DiagnosticContext): DiagnosticCheck {
        val id = "inventory_tracking"
        val rule = "Shopify tracks inventory"
        val codeReference = "$INVENTORY_UPDATER_REF:413, 457-460"
        val settings = context[DiagnosticSections.SYNC_SETTINGS]
        val options = context[DiagnosticSections.INVENTORY_STATE].options
        val untracked = options.filter { it.trackInventory == false }
        val handling = settings.untrackedInventoryHandling
        val evidence = untracked.map { "${it.label}: track_inventory = false · untracked handling = ${handling ?: "not set"}" }
            .ifEmpty { listOf("${options.size} of ${options.size} matched options are tracked") }
        if (untracked.isEmpty()) {
            return DiagnosticChecks.pass(
                id = id,
                rule = rule,
                evidence = evidence,
                note = "track_inventory isn't recorded for some options; they count as tracked."
                    .takeIf { options.any { it.trackInventory == null } },
                codeReference = codeReference,
            )
        }
        val mirrorsUntracked = settings.untrackedInventoryHandlingSettingOn && handling == UntrackedInventoryHandling.MIRROR_POS
        if (mirrorsUntracked) {
            return DiagnosticChecks.pass(
                id = id,
                rule = rule,
                evidence = evidence,
                note = "The brand mirrors untracked variants, so Faire shows them as Untracked.",
                codeReference = codeReference,
            )
        }
        return DiagnosticChecks.fail(
            id = id,
            rule = rule,
            impact = SyncFailureImpact.INVENTORY_SKIPPED,
            evidence = evidence + "Untracked inventory handling setting is ${onOff(settings.untrackedInventoryHandlingSettingOn)}",
            note = "Pushes skip these options, so Faire keeps its last quantity.",
            codeReference = codeReference,
        )
    }
}

internal object InventoryCaseSizeRule : SingleCheckRule(
    SyncStageKey.INVENTORY_SETUP,
    DiagnosticSections.SYNC_SETTINGS,
    DiagnosticSections.INVENTORY_STATE,
) {
    override fun check(context: DiagnosticContext): DiagnosticCheck {
        val settings = context[DiagnosticSections.SYNC_SETTINGS]
        val legacy = settings.shopifySellingMethodUpdatedAt == null && settings.caseSizingSettingOn
        val options = context[DiagnosticSections.INVENTORY_STATE].options
        return DiagnosticChecks.pass(
            id = "inventory_case_size",
            rule = "Case-size multiplier",
            evidence = listOf(
                "Selling method = ${settings.shopifySellingMethod}, default case size = ${settings.defaultCaseSize}",
                if (legacy) {
                    "Legacy case-pack branch: selling method was never saved and case sizing by unit multiplier is on"
                } else {
                    "Selling-method branch"
                },
            ) + options.map { option ->
                val multiplier = if (legacy) option.faireProductUnitMultiplier ?: 1 else option.caseSize
                "${option.label}: product unit multiplier = ${option.faireProductUnitMultiplier ?: "not set"} · " +
                    "Shopify stock × $multiplier"
            },
            codeReference = "$INVENTORY_UPDATER_REF:406-440",
        )
    }
}

private fun onOff(on: Boolean): String = if (on) "on" else "off"
