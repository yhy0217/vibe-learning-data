package com.faire.shop_integration.faire.brand.admin.diagnostics

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shop_integration.AdminShopifyProductDiagnosticsResponse.DiagnosticCheckStatus
import com.faire.shop_integration.AdminShopifyProductDiagnosticsResponse.SyncFailureImpact
import com.faire.shop_integration.BrandLinkSummary.IntegrationOnboardingStage
import com.faire.shop_integration.PosLocationInventorySyncMode
import com.faire.shop_integration.faire.brand.admin.diagnostics.rules.InventoryCaseSizeRule
import com.faire.shop_integration.faire.brand.admin.diagnostics.rules.InventoryLinkReadyRule
import com.faire.shop_integration.faire.brand.admin.diagnostics.rules.InventoryOptionsMatchedRule
import com.faire.shop_integration.faire.brand.admin.diagnostics.rules.InventorySyncOnRule
import com.faire.shop_integration.faire.brand.admin.diagnostics.rules.InventorySyncedLocationsRule
import com.faire.shop_integration.faire.brand.admin.diagnostics.rules.InventoryTrackingRule
import com.faire.shop_integration.faire.brand.admin.diagnostics.sections.InventoryStateSnapshot
import com.faire.shop_integration.faire.brand.admin.diagnostics.sections.PosLocationFacts
import com.faire.shop_integration.link.brand.DbBrandLink.ShopifySellingMethod
import com.faire.shop_integration.link.brand.UntrackedInventoryHandling
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BRAND_SHOPIFY_ADMIN)
internal class InventorySyncRulesTest {
    private val faireOption = DiagnosticFixtures.faireOption()

    @Test
    fun `link ready fails on unfinished setup with the onboarding guidance`() {
        val context = DiagnosticFixtures.syncContext(
            brandLinks = DiagnosticFixtures.brandLinks(
                DiagnosticFixtures.brandLink(onboardingStage = IntegrationOnboardingStage.NOT_STARTED),
                isReleased = true,
            ),
        )

        val check = InventoryLinkReadyRule.check(context)

        assertThat(check.status).isEqualTo(DiagnosticCheckStatus.FAIL)
        assertThat(check.impact).isEqualTo(SyncFailureImpact.INVENTORY_SKIPPED)
        assertThat(check.guidanceKey).isEqualTo("onboarding_stage")
    }

    @Test
    fun `link ready passes with the active brand link guidance`() {
        val check = InventoryLinkReadyRule.check(DiagnosticFixtures.syncContext())

        assertThat(check.status).isEqualTo(DiagnosticCheckStatus.PASS)
        assertThat(check.guidanceKey).isEqualTo("active_brand_link")
    }

    @Test
    fun `inventory sync off skips the push`() {
        val check = InventorySyncOnRule.check(
            DiagnosticFixtures.syncContext(settings = DiagnosticFixtures.syncSettings(inventorySyncEnabled = false)),
        )

        assertThat(check.status).isEqualTo(DiagnosticCheckStatus.FAIL)
        assertThat(check.impact).isEqualTo(SyncFailureImpact.INVENTORY_SKIPPED)
        assertThat(check.evidence).containsExactly("inventory_sync_enabled = false")
    }

    @Test
    fun `all locations passes with a note and fails with no active location`() {
        val passing = InventorySyncedLocationsRule.check(DiagnosticFixtures.syncContext())
        val failing = InventorySyncedLocationsRule.check(
            DiagnosticFixtures.syncContext(settings = DiagnosticFixtures.syncSettings(activeLocationExternalIds = setOf())),
        )

        assertThat(passing.status).isEqualTo(DiagnosticCheckStatus.PASS)
        assertThat(passing.note).contains("only the active locations")
        assertThat(failing.status).isEqualTo(DiagnosticCheckStatus.FAIL)
    }

    @Test
    fun `selected locations count only the selected locations that are still active`() {
        val settings = DiagnosticFixtures.syncSettings(
            inventorySyncMode = PosLocationInventorySyncMode.SELECTED_LOCATIONS,
            selectedLocations = listOf(
                PosLocationFacts(externalId = "a", name = "Warehouse", active = true),
                PosLocationFacts(externalId = "b", name = "Shop", active = true),
            ),
        )
        val noneActive = settings.copy(selectedLocations = settings.selectedLocations.map { it.copy(active = false) })

        val passing = InventorySyncedLocationsRule.check(DiagnosticFixtures.syncContext(settings = settings))
        val failing = InventorySyncedLocationsRule.check(DiagnosticFixtures.syncContext(settings = noneActive))

        assertThat(passing.status).isEqualTo(DiagnosticCheckStatus.PASS)
        assertThat(passing.evidence.first()).isEqualTo("SELECTED · 2 of 2 locations active")
        assertThat(failing.status).isEqualTo(DiagnosticCheckStatus.FAIL)
        assertThat(failing.impact).isEqualTo(SyncFailureImpact.INVENTORY_SKIPPED)
    }

    @Test
    fun `an unknown inventory mode can't be verified`() {
        val check = InventorySyncedLocationsRule.check(
            DiagnosticFixtures.syncContext(
                settings = DiagnosticFixtures.syncSettings(
                    inventorySyncMode = PosLocationInventorySyncMode.POS_LOCATION_INVENTORY_SYNC_MODE_UNKNOWN,
                ),
            ),
        )

        assertThat(check.status).isEqualTo(DiagnosticCheckStatus.CANNOT_VERIFY)
    }

    @Test
    fun `an unmatched option fails options matched`() {
        val context = DiagnosticFixtures.syncContext(
            product = DiagnosticFixtures.product(listOf(DiagnosticFixtures.variant(id = 1), DiagnosticFixtures.variant(id = 2))),
        )

        val check = InventoryOptionsMatchedRule.check(context)

        assertThat(check.status).isEqualTo(DiagnosticCheckStatus.FAIL)
        assertThat(check.evidence).containsExactly("1 of 2 options MATCHED", "Red2: no match")
    }

    @Test
    fun `an untracked option fails unless the brand mirrors untracked inventory with the setting on`() {
        val untracked = InventoryStateSnapshot(listOf(DiagnosticFixtures.inventoryOption(1, trackInventory = false)))
        val mirror = DiagnosticFixtures.syncSettings(untrackedInventoryHandling = UntrackedInventoryHandling.MIRROR_POS)

        val ignored = InventoryTrackingRule.check(DiagnosticFixtures.syncContext(faireOption, inventoryState = untracked))
        val mirrored = InventoryTrackingRule.check(
            DiagnosticFixtures.syncContext(faireOption, inventoryState = untracked, settings = mirror),
        )
        val mirrorWithoutSetting = InventoryTrackingRule.check(
            DiagnosticFixtures.syncContext(
                faireOption,
                inventoryState = untracked,
                settings = mirror.copy(untrackedInventoryHandlingSettingOn = false),
            ),
        )

        assertThat(ignored.status).isEqualTo(DiagnosticCheckStatus.FAIL)
        assertThat(ignored.evidence.first()).isEqualTo("Red1: track_inventory = false · untracked handling = IGNORE")
        assertThat(ignored.note).contains("Faire keeps its last quantity")
        assertThat(mirrored.status).isEqualTo(DiagnosticCheckStatus.PASS)
        assertThat(mirrored.note).contains("Untracked")
        assertThat(mirrorWithoutSetting.status).isEqualTo(DiagnosticCheckStatus.FAIL)
    }

    @Test
    fun `an option without a recorded track_inventory counts as tracked`() {
        val state = InventoryStateSnapshot(listOf(DiagnosticFixtures.inventoryOption(1, trackInventory = null)))

        val check = InventoryTrackingRule.check(DiagnosticFixtures.syncContext(faireOption, inventoryState = state))

        assertThat(check.status).isEqualTo(DiagnosticCheckStatus.PASS)
        assertThat(check.note).contains("count as tracked")
    }

    @Test
    fun `case size shows the selling-method branch and the legacy branch`() {
        val state = InventoryStateSnapshot(
            listOf(DiagnosticFixtures.inventoryOption(1, unitMultiplier = 6, caseSize = 6)),
        )
        val caseSettings = DiagnosticFixtures.syncSettings(shopifySellingMethod = ShopifySellingMethod.CASE, defaultCaseSize = 12)

        val sellingMethod = InventoryCaseSizeRule.check(
            DiagnosticFixtures.syncContext(faireOption, inventoryState = state, settings = caseSettings),
        )
        val legacy = InventoryCaseSizeRule.check(
            DiagnosticFixtures.syncContext(
                faireOption,
                inventoryState = state,
                settings = caseSettings.copy(shopifySellingMethodUpdatedAt = null, caseSizingSettingOn = true),
            ),
        )

        assertThat(sellingMethod.status).isEqualTo(DiagnosticCheckStatus.PASS)
        assertThat(sellingMethod.evidence).contains("Selling-method branch", "Red1: product unit multiplier = 6 · Shopify stock × 6")
        assertThat(legacy.evidence[1]).startsWith("Legacy case-pack branch")
    }
}
