package com.faire.shop_integration.faire.brand.admin.diagnostics

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shop_integration.AdminShopifyProductDiagnosticsResponse.DiagnosticCheck
import com.faire.shop_integration.faire.brand.admin.diagnostics.engine.DiagnosticChecks
import com.faire.shop_integration.faire.brand.admin.diagnostics.engine.DiagnosticContext
import com.faire.shop_integration.faire.brand.admin.diagnostics.engine.DiagnosticSection
import com.faire.shop_integration.faire.brand.admin.diagnostics.engine.DiagnosticSectionLoader
import com.faire.shop_integration.faire.brand.admin.diagnostics.engine.DiagnosticSubject
import com.faire.shop_integration.faire.brand.admin.diagnostics.engine.DiagnosticsEngine
import com.faire.shop_integration.faire.brand.admin.diagnostics.engine.SingleCheckRule
import com.faire.shop_integration.faire.brand.admin.diagnostics.engine.SyncStageKey
import com.faire.shop_integration.faire.brand.admin.diagnostics.rules.ContentMasterOnRule
import com.faire.shop_integration.faire.brand.admin.diagnostics.rules.InventorySyncOnRule
import com.faire.shop_integration.faire.brand.admin.diagnostics.rules.PriceSyncOnRule
import com.faire.shop_integration.faire.brand.admin.diagnostics.sections.DiagnosticSections
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

private val NAME = DiagnosticSection.of<String>("name")
private val LENGTH = DiagnosticSection.of<Int>("length")
private val UNAVAILABLE = DiagnosticSection.of<String>("unavailable")

@TagProductArea(ProductArea.BRAND_SHOPIFY_ADMIN)
internal class DiagnosticsEngineTest {
    private val subject = DiagnosticSubject(brandToken = DiagnosticFixtures.BRAND_TOKEN)
    private val nameLoader = FakeLoader(NAME, setOf()) { "Mug" }
    private val lengthLoader = FakeLoader(LENGTH, setOf(NAME)) { context -> context[NAME].length }
    private val unavailableLoader = FakeLoader(UNAVAILABLE, setOf()) { null }
    private val engine = DiagnosticsEngine(listOf(nameLoader, lengthLoader, unavailableLoader))

    @Test
    fun `loads only the sections the rules need`() {
        engine.start(subject, DiagnosticFixtures.NOW)
            .evaluate(listOf(rule("name_check", SyncStageKey.VARIANT_IMPORTER, NAME)))

        assertThat(nameLoader.loadCount).isEqualTo(1)
        assertThat(lengthLoader.loadCount).isEqualTo(0)
        assertThat(unavailableLoader.loadCount).isEqualTo(0)
    }

    @Test
    fun `loads a shared section once and passes it to dependent loaders`() {
        val stages = engine.start(subject, DiagnosticFixtures.NOW).evaluate(
            listOf(
                rule("name_check", SyncStageKey.VARIANT_IMPORTER, NAME),
                rule("length_check", SyncStageKey.VARIANT_IMPORTER, LENGTH) { context -> "length ${context[LENGTH]}" },
            ),
        )

        assertThat(nameLoader.loadCount).isEqualTo(1)
        assertThat(stages.getValue(SyncStageKey.VARIANT_IMPORTER).checks.map { it.evidence.single() })
            .containsExactly("Mug", "length 3")
    }

    @Test
    fun `reuses sections the rules loaded when building a context afterwards`() {
        val run = engine.start(subject, DiagnosticFixtures.NOW)
        run.evaluate(listOf(rule("name_check", SyncStageKey.VARIANT_IMPORTER, NAME)))

        val context = run.contextFor(setOf(NAME, LENGTH))

        assertThat(context?.get(LENGTH)).isEqualTo(3)
        assertThat(nameLoader.loadCount).isEqualTo(1)
        assertThat(lengthLoader.loadCount).isEqualTo(1)
    }

    @Test
    fun `builds no context when a requested section doesn't apply to the subject`() {
        assertThat(engine.start(subject, DiagnosticFixtures.NOW).contextFor(setOf(NAME, UNAVAILABLE))).isNull()
    }

    @Test
    fun `skips rules whose section doesn't apply to the subject`() {
        val stages = engine.start(subject, DiagnosticFixtures.NOW).evaluate(
            listOf(rule("unavailable_check", SyncStageKey.VARIANT_IMPORTER, UNAVAILABLE)),
        )

        assertThat(stages).isEmpty()
    }

    @Test
    fun `groups checks under the stage each rule declares`() {
        val stages = engine.start(subject, DiagnosticFixtures.NOW).evaluate(
            listOf(
                rule("late", SyncStageKey.RECENT_IMPORTS, NAME),
                rule("early", SyncStageKey.MATCH_STATE, NAME),
            ),
        )

        assertThat(stages.keys).containsExactlyInAnyOrder(SyncStageKey.MATCH_STATE, SyncStageKey.RECENT_IMPORTS)
        assertThat(stages.getValue(SyncStageKey.RECENT_IMPORTS).checks.single().id).isEqualTo("late")
    }

    @Test
    fun `a rule can't read a section it didn't declare`() {
        val undeclaredRead = rule("sneaky", SyncStageKey.VARIANT_IMPORTER, NAME) { context -> "${context[LENGTH]}" }

        assertThatThrownBy { engine.start(subject, DiagnosticFixtures.NOW).evaluate(listOf(undeclaredRead)) }
            .isInstanceOf(IllegalStateException::class.java)
            .hasMessageContaining("length")
    }

    @Test
    fun `sync rules give no stage when the sync settings section doesn't apply, and share one settings load`() {
        val settingsLoader = FakeLoader(DiagnosticSections.SYNC_SETTINGS, setOf()) { null }
        val syncRules = listOf(InventorySyncOnRule, PriceSyncOnRule, ContentMasterOnRule)

        val stages = DiagnosticsEngine(listOf(settingsLoader)).start(subject, DiagnosticFixtures.NOW).evaluate(syncRules)

        assertThat(stages).isEmpty()
        assertThat(settingsLoader.loadCount).isEqualTo(1)
    }

    @Test
    fun `sync rules fill one stage each from a shared settings load`() {
        val settingsLoader = FakeLoader(DiagnosticSections.SYNC_SETTINGS, setOf()) { DiagnosticFixtures.syncSettings() }

        val stages = DiagnosticsEngine(listOf(settingsLoader)).start(subject, DiagnosticFixtures.NOW)
            .evaluate(listOf(InventorySyncOnRule, PriceSyncOnRule, ContentMasterOnRule))

        assertThat(stages.keys).containsExactlyInAnyOrder(
            SyncStageKey.INVENTORY_SETUP,
            SyncStageKey.PRICE_SETUP,
            SyncStageKey.CONTENT_SYNC,
        )
        assertThat(settingsLoader.loadCount).isEqualTo(1)
    }

    private fun rule(
        id: String,
        stage: SyncStageKey,
        section: DiagnosticSection<*>,
        evidence: (DiagnosticContext) -> String = { context -> context[NAME] },
    ) = object : SingleCheckRule(stage, section) {
        override fun check(context: DiagnosticContext): DiagnosticCheck =
            DiagnosticChecks.pass(id = id, rule = id, evidence = listOf(evidence(context)))
    }

    private class FakeLoader<T : Any>(
        override val section: DiagnosticSection<T>,
        override val dependsOn: Set<DiagnosticSection<*>>,
        private val value: (DiagnosticContext) -> T?,
    ) : DiagnosticSectionLoader<T> {
        var loadCount = 0

        override fun load(context: DiagnosticContext): T? {
            loadCount++
            return value(context)
        }
    }
}
