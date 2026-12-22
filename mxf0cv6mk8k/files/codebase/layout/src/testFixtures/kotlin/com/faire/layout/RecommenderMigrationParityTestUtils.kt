package com.faire.layout

import com.faire.layout.SduiCarouselSetting.SDUI_SLATE_CAROUSEL_261006
import com.faire.proto.data.Component
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.LayoutElementData
import com.faire.proto.data.ViewLayout
import com.faire.settings.SettingsMutator
import com.faire.settings.definitions.TypedFeatureSetting
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat

/**
 * Reusable end-to-end parity test utility for migrating a legacy recommender to a native SDUI
 * [com.faire.layout_compiler.ComponentProducerRecommender].
 *
 * ## What it compares
 *
 * It renders the page twice from the same surface — once with the migration gate OFF (control =
 * legacy recommender) and once ON (treatment = modern recommender) — and asserts the migrated
 * component is equivalent across the two arms. The actual comparison is delegated to
 * [SduiComponentParity], so it is a **whole-`Component` ProtoDiffer diff**: every field must match
 * except the volatile ids that are auto-ignored (`Component.id`, `requestId`, ...) and the small,
 * explicit allow-list of known legacy-vs-modern field migrations (e.g. `loggingData.componentType`,
 * the new `SDUIText` title field, 0- vs 1-indexed `tilePosition`). Anything else fails the test.
 *
 * On top of the content diff it also asserts **position parity**: the migrated component keeps the
 * same slot among its sibling components when the gate flips (sibling ordering lives on the
 * surrounding [ViewLayout], not on the component, so it can't be checked by the proto diff alone).
 *
 * ## How this handles "LayoutElement-only" recommenders
 *
 * A legacy LayoutElement-only recommender authors a raw `LayoutElement`, not a `Component` — the
 * `Component` is produced by `GenericServerDrivenLayoutConverter` later in the pipeline. This util
 * never compares recommender outputs directly; it compares the **rendered `Component`s** from a full
 * page fetch. So on the control arm the production pipeline runs
 * `legacy recommender -> LayoutElement -> GenericServerDrivenLayoutConverter -> Component`, and on
 * the treatment arm `modern ComponentProducerRecommender -> Component`. Both sides therefore yield a
 * `Component` built exactly the way production builds it, and the diff above compares them. The
 * conversion happens inside the caller's [regenerateAndFetchPage] (the real fetch), so there is no
 * separate/duplicated converter call to drift from production — which is why this util works
 * unchanged for both LayoutElement-only and already-SDUI-authoring recommenders.
 *
 * ## Caller responsibilities (see the "Stability gotchas" section of the Execution Tracker)
 *
 * - Pin any per-request ranking shuffle to a no-op (e.g. `standardDeviation = 0`) in test setup, so
 *   the legacy (offline) and modern (per-request) pipelines produce the same deterministic order.
 * - Ensure [regenerateAndFetchPage] rebuilds cached layout for the current arm (e.g. by running the
 *   global layout calculator task), or the second arm may read the first arm's cache.
 */
class RecommenderMigrationParityTestUtils @Inject internal constructor(
    private val settingsMutator: SettingsMutator,
) {
    /** A captured arm: the migrated [component] plus the ordered names of every component on the page. */
    data class MigrationArm(
        val component: Component,
        val siblingComponentNames: List<String>,
    )

    /** A captured arm for recommenders that emit multiple components (e.g. viewport splits or stacks). */
    data class MigrationStackArm(
        val components: List<Component>,
        val siblingComponentNames: List<String>,
    )

    /** The two elements captured by [assertLegacyEndpointElementParity], for extra per-test assertions. */
    data class LegacyEndpointParityElements(
        val legacyElement: LayoutElement,
        val modernElement: LayoutElement,
    )

    /**
     * Sets [migrationSetting] to [enabled], re-renders the page via [regenerateAndFetchPage], and
     * returns the single component named [componentName] together with the page's ordered component
     * names. Fails unless the page contains exactly one component with that name — the migration gate
     * must make the legacy and modern recommenders mutually exclusive per request.
     */
    fun <I> captureArm(
        migrationSetting: TypedFeatureSetting<Boolean, I>,
        enabled: Boolean,
        componentName: String,
        regenerateAndFetchPage: () -> ViewLayout,
    ): MigrationArm {
        writeArmSettings(migrationSetting, enabled)
        val viewLayout = regenerateAndFetchPage()

        val matches = viewLayout.getComponentsByName(componentName)
        val component = matches.singleOrNull() ?: error(
            "Expected exactly one component named '$componentName' with migration enabled=$enabled, " +
                "found ${matches.size}. The migration gate must make the legacy and modern " +
                "recommenders mutually exclusive (each returns null on the opposite arm).",
        )
        val siblingComponentNames = viewLayout.getComponents().mapNotNull { it.loggingData?.componentName }
        return MigrationArm(component = component, siblingComponentNames = siblingComponentNames)
    }

    /**
     * Like [captureArm], but returns every component named [componentName] on the page (in render order).
     * Use for viewport-split recommenders that emit multiple components with the same name.
     */
    fun <I> captureArms(
        migrationSetting: TypedFeatureSetting<Boolean, I>,
        enabled: Boolean,
        componentName: String,
        regenerateAndFetchPage: () -> ViewLayout,
    ): MigrationStackArm {
        writeArmSettings(migrationSetting, enabled)
        val viewLayout = regenerateAndFetchPage()

        val components = viewLayout.getComponentsByName(componentName)
        if (components.isEmpty()) {
            error(
                "Expected at least one component named '$componentName' with migration enabled=$enabled, " +
                    "found 0.",
            )
        }
        val siblingComponentNames = viewLayout.getComponents().mapNotNull { it.loggingData?.componentName }
        return MigrationStackArm(components = components, siblingComponentNames = siblingComponentNames)
    }

    /**
     * Captures one component per entry in [componentNames], in the same order. Fails unless each name
     * resolves to exactly one component — use for multi-component stacks like banner + header pairs.
     */
    private fun <I> captureComponentStack(
        migrationSetting: TypedFeatureSetting<Boolean, I>,
        enabled: Boolean,
        componentNames: List<String>,
        regenerateAndFetchPage: () -> ViewLayout,
    ): MigrationStackArm {
        writeArmSettings(migrationSetting, enabled)
        val viewLayout = regenerateAndFetchPage()

        val components = componentNames.map { componentName ->
            val matches = viewLayout.getComponentsByName(componentName)
            matches.singleOrNull() ?: error(
                "Expected exactly one component named '$componentName' with migration enabled=$enabled, " +
                    "found ${matches.size}.",
            )
        }
        val siblingComponentNames = viewLayout.getComponents().mapNotNull { it.loggingData?.componentName }
        return MigrationStackArm(components = components, siblingComponentNames = siblingComponentNames)
    }

    /**
     * Asserts a carousel migration is at parity: captures the control (gate off, legacy) and
     * treatment (gate on, modern) arms, asserts the carousels are equivalent via
     * [SduiComponentParity.assertCarouselComponentMigration] (whole-`Component` diff), and asserts the
     * migrated carousel keeps its position among sibling components.
     */
    fun <I> assertCarouselMigrationParity(
        migrationSetting: TypedFeatureSetting<Boolean, I>,
        componentName: String,
        extraAllowedDiffPaths: Set<String> = setOf(),
        regenerateAndFetchPage: () -> ViewLayout,
    ) = assertMigrationParity(
        migrationSetting = migrationSetting,
        componentName = componentName,
        regenerateAndFetchPage = regenerateAndFetchPage,
        assertComponentParity = { control, treatment ->
            SduiComponentParity.assertCarouselComponentMigration(control, treatment, extraAllowedDiffPaths)
        },
    )

    /** Product-grid analog of [assertCarouselMigrationParity]. */
    fun <I> assertGridMigrationParity(
        migrationSetting: TypedFeatureSetting<Boolean, I>,
        componentName: String,
        extraAllowedDiffPaths: Set<String> = setOf(),
        regenerateAndFetchPage: () -> ViewLayout,
    ) = assertMigrationParity(
        migrationSetting = migrationSetting,
        componentName = componentName,
        regenerateAndFetchPage = regenerateAndFetchPage,
        assertComponentParity = { control, treatment ->
            SduiComponentParity.assertGridComponentMigration(control, treatment, extraAllowedDiffPaths)
        },
    )

    /**
     * Banner-family analog of [assertCarouselMigrationParity] for any banner proto kind. Pass every
     * component name produced by the recommender in render order — a one-element list for a single
     * component, or multiple names for a stack (e.g. `listOf("banner_web", "header_web")`). Each
     * name must resolve to exactly one component per arm.
     *
     * For recommenders that emit multiple components sharing the same name (e.g. viewport-specific
     * variants), use [captureArms] + [SduiComponentParity.assertBannerFamilyStackMigration] directly.
     */
    fun <I> assertBannerFamilyMigrationParity(
        migrationSetting: TypedFeatureSetting<Boolean, I>,
        componentNames: List<String>,
        regenerateAndFetchPage: () -> ViewLayout,
        extraAllowedDiffPaths: Set<String> = setOf(),
    ) {
        val control = captureComponentStack(migrationSetting, false, componentNames, regenerateAndFetchPage)
        val treatment = captureComponentStack(migrationSetting, true, componentNames, regenerateAndFetchPage)

        SduiComponentParity.assertBannerFamilyStackMigration(
            control = control.components,
            treatment = treatment.components,
            extraAllowedDiffPaths = extraAllowedDiffPaths,
        )

        if (control.siblingComponentNames != treatment.siblingComponentNames) {
            throw AssertionError(
                "Migrated component stack $componentNames changed its page position when the gate flipped. " +
                    "Bind the modern recommender immediately after its legacy counterpart so the slot " +
                    "stays stable.\n" +
                    "  control siblings:   ${control.siblingComponentNames}\n" +
                    "  treatment siblings: ${treatment.siblingComponentNames}",
            )
        }
    }

    /**
     * Asserts a migrated recommender keeps serving the legacy `LayoutElement`-only endpoint at
     * parity: fetches the endpoint's elements via [fetchLayoutElements] with the gate off (legacy
     * recommender) and on (modern recommender's
     * [com.faire.layout_compiler.LayoutCompilerContext.convertToLegacyLayoutElementComponents]
     * branch), selects the element whose `onClickEventName` is [componentName] on each arm, and
     * asserts field-level equivalence.
     *
     * Compared: element type, placement, displayPage, categoryPageIdentifier, platform, priority,
     * retailerIdentifier, all copy fields (mainText/descriptionText and their colors), CTA fields,
     * `loggingData.componentContainerDefinition`, tokens, `rpcProducts` (by token), and
     * `layoutElementData` tiles (by token, across the lean / with-brand / quick-add / brand tile
     * families).
     * Intentionally not compared: `recommenderClassName` (the modern recommender stamps its own
     * class name), `identifier` (offline-stamping metadata), and per-request values — tile
     * impression ids are ignored via the by-token comparison and `loggingData.requestId` is compared
     * by presence only.
     *
     * The closure is invoked once per arm after the gate is written; it must regenerate any cached
     * layout the surface reads (e.g. run the global layout calculator task) when the gate affects
     * generation. Returns the (legacy, modern) pair for recommender-specific extra assertions.
     */
    fun <I> assertLegacyEndpointElementParity(
        migrationSetting: TypedFeatureSetting<Boolean, I>,
        componentName: String,
        fetchLayoutElements: () -> List<LayoutElement>,
    ): LegacyEndpointParityElements {
        val legacyElement = captureLegacyEndpointElement(
            migrationSetting,
            enabled = false,
            componentName = componentName,
            fetchLayoutElements = fetchLayoutElements,
        )
        val modernElement = captureLegacyEndpointElement(
            migrationSetting,
            enabled = true,
            componentName = componentName,
            fetchLayoutElements = fetchLayoutElements,
        )

        assertThat(modernElement.type).isEqualTo(legacyElement.type)
        assertThat(modernElement.placement).isEqualTo(legacyElement.placement)
        assertThat(modernElement.displayPage).isEqualTo(legacyElement.displayPage)
        assertThat(modernElement.categoryPageIdentifier).isEqualTo(legacyElement.categoryPageIdentifier)
        assertThat(modernElement.platform).isEqualTo(legacyElement.platform)
        assertThat(modernElement.priority).isEqualTo(legacyElement.priority)
        assertThat(modernElement.retailerIdentifier).isEqualTo(legacyElement.retailerIdentifier)
        assertThat(modernElement.mainText).isEqualTo(legacyElement.mainText)
        assertThat(modernElement.mainTextColor).isEqualTo(legacyElement.mainTextColor)
        assertThat(modernElement.descriptionText).isEqualTo(legacyElement.descriptionText)
        assertThat(modernElement.descriptionTextColor).isEqualTo(legacyElement.descriptionTextColor)
        assertThat(modernElement.ctaText).isEqualTo(legacyElement.ctaText)
        assertThat(modernElement.ctaLink).isEqualTo(legacyElement.ctaLink)
        assertThat(modernElement.loggingData?.componentContainerDefinition)
            .isEqualTo(legacyElement.loggingData?.componentContainerDefinition)
        assertThat(modernElement.loggingData?.requestId != null)
            .isEqualTo(legacyElement.loggingData?.requestId != null)
        assertThat(modernElement.tokens).isEqualTo(legacyElement.tokens)
        assertThat(modernElement.rpcProducts.map { it.token })
            .isEqualTo(legacyElement.rpcProducts.map { it.token })
        assertThat(modernElement.layoutElementData.map { tileIdentity(it) })
            .isEqualTo(legacyElement.layoutElementData.map { tileIdentity(it) })

        return LegacyEndpointParityElements(legacyElement = legacyElement, modernElement = modernElement)
    }

    private fun <I> captureLegacyEndpointElement(
        migrationSetting: TypedFeatureSetting<Boolean, I>,
        enabled: Boolean,
        componentName: String,
        fetchLayoutElements: () -> List<LayoutElement>,
    ): LayoutElement {
        writeArmSettings(migrationSetting, enabled)
        val matches = fetchLayoutElements().filter { it.onClickEventName == componentName }
        return matches.singleOrNull() ?: error(
            "Expected exactly one LayoutElement with onClickEventName '$componentName' with migration " +
                "enabled=$enabled, found ${matches.size}. The migration gate must make the legacy and " +
                "modern recommenders mutually exclusive (each returns null on the opposite arm).",
        )
    }

    private fun <I> writeArmSettings(migrationSetting: TypedFeatureSetting<Boolean, I>, enabled: Boolean) {
        settingsMutator.writeSingleValue(migrationSetting, enabled)
        settingsMutator.writeSingleValue(SDUI_SLATE_CAROUSEL_261006, false)
    }

    /**
     * Stable per-tile identity for cross-arm comparison: the product (and brand, where the tile
     * family carries one) tokens, ignoring per-request values like impression ids.
     */
    private fun tileIdentity(data: LayoutElementData): Any? {
        return when {
            data.leanProductWithBrandTile != null -> listOf(
                data.leanProductWithBrandTile!!.product!!.product!!.token,
                data.leanProductWithBrandTile!!.brand!!.token,
            )
            data.leanProductTile != null -> data.leanProductTile!!.product!!.token
            data.quickAddProductTile != null -> data.quickAddProductTile!!.product!!.token
            data.brandTile != null -> data.brandTile!!.token
            else -> data
        }
    }

    private fun <I> assertMigrationParity(
        migrationSetting: TypedFeatureSetting<Boolean, I>,
        componentName: String,
        regenerateAndFetchPage: () -> ViewLayout,
        assertComponentParity: (control: Component, treatment: Component) -> Unit,
    ) {
        val control = captureArm(
            migrationSetting,
            enabled = false,
            componentName = componentName,
            regenerateAndFetchPage = regenerateAndFetchPage,
        )
        val treatment = captureArm(
            migrationSetting,
            enabled = true,
            componentName = componentName,
            regenerateAndFetchPage = regenerateAndFetchPage,
        )

        assertComponentParity(control.component, treatment.component)

        if (control.siblingComponentNames != treatment.siblingComponentNames) {
            throw AssertionError(
                "Migrated component '$componentName' changed its page position when the gate flipped. " +
                    "Bind the modern recommender immediately after its legacy counterpart so the slot " +
                    "stays stable.\n" +
                    "  control siblings:   ${control.siblingComponentNames}\n" +
                    "  treatment siblings: ${treatment.siblingComponentNames}",
            )
        }
    }
}
