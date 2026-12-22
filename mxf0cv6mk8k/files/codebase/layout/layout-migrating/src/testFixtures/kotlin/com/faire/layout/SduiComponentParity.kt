package com.faire.layout

import com.faire.core.protos.diff.ProtoDiffer
import com.faire.proto.data.Component
import com.faire.proto.data.Layout
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.LayoutSection
import com.faire.proto.data.Section
import com.faire.proto.data.StackLayout
import com.squareup.wire.Message

/**
 * Asserts two SDUI protos (e.g. control vs. treatment [Component]s in a migration) are equivalent via
 * [ProtoDiffer], which compares every field except those annotated `(faire.common.diffIgnore) = ALWAYS`
 * (volatile ids like `Component.id` / `requestId` / `impressionId`).
 *
 * There is no built-in field allow-list: each test passes the exact [allowedDiffPaths] it knowingly
 * differs on, so anything else fails. Diff paths are rooted at the message's simple class name and
 * list indices are canonicalized to `[*]` (e.g. `Component.carouselComponent.tiles[*].loggingData.tilePosition`).
 *
 * [ProtoDiffer] compares repeated fields in order, so sort lists into a matching order before
 * comparing when order legitimately differs (e.g. per-request ranking).
 */
object SduiComponentParity {
    private val LIST_INDEX_REGEX = Regex("""\[\d+]""")

    /** Identifies which banner-family proto is populated on a [Component]. */
    enum class BannerFamilyComponentKind {
        BANNER,
        HEADER,
        MARKET_BANNER,
        HOMEPAGE_BANNER_CAROUSEL,
        BRAND_REVIEW_BANNER,
        GROW_WITH_FAIRE_BANNER,
    }

    /**
     * Intended legacy-vs-modern diffs tolerated for every carousel migration (product or brand tiles):
     * - `loggingData.componentType` — legacy stamps the `LayoutElement` type, modern the `CarouselComponent` class.
     * - `carouselComponent.style.responsiveTileSpacing` — modern documents the intended responsive
     *   8/16 spacing here for forward compatibility; legacy leaves it unset. Both leave the simple
     *   `tileSpacing` field null (so the frontend applies its default gap), so `tileSpacing` itself
     *   must match and is intentionally NOT allow-listed.
     * - `carouselComponent.tiles[*].loggingData.tilePosition` — legacy 1-indexed, modern 0-indexed.
     * - `onView` / `loggingData.impressionPath` — legacy fires the client impression beacon via an
     *   `onView` [Action] built from `LayoutElement.impressionPathOverride`; modern carousels report
     *   the same path directly on `loggingData.impressionPath` instead, per
     *   [com.faire.layout.recommendations.sdui.RecommenderProductCarouselBuilder]. Same client-visible
     *   impression tracking, different (old vs new) SDUI wire mechanism.
     */
    private val CAROUSEL_MIGRATION_ALLOWED_DIFF_PATHS = setOf(
        "Component.loggingData.componentType",
        "Component.loggingData.impressionPath",
        "Component.onView",
        "Component.carouselComponent.style.responsiveTileSpacing",
        "Component.carouselComponent.tiles[*].loggingData.tilePosition",
    )

    /**
     * Intended legacy-vs-modern diffs tolerated for every grid migration (product or brand tiles):
     * - `loggingData.componentType` — legacy stamps the `LayoutElement` type, modern the `GridComponent` class.
     * - `gridComponent.gridTitle` — modern-only `SDUIText` field; copy is checked separately.
     * - `gridComponent.density` — legacy sets the deprecated `GridDensity`, modern leaves it unset
     *   (clients read `columnLayout` instead).
     * - `gridComponent.tiles[*].loggingData.tilePosition` — legacy 1-indexed, modern 0-indexed.
     */
    private val GRID_MIGRATION_ALLOWED_DIFF_PATHS = setOf(
        "Component.loggingData.componentType",
        "Component.gridComponent.gridTitle",
        "Component.gridComponent.density",
        "Component.gridComponent.tiles[*].loggingData.tilePosition",
    )

    /**
     * Intended legacy-vs-modern diffs tolerated for every [com.faire.proto.data.BannerComponent] migration:
     * - `loggingData.componentType` — legacy stamps the `LayoutElement` type, modern the `BannerComponent` class.
     * - `bannerComponent.banner*` — modern-only `SDUIText` / `SDUIButton` fields; copy is checked separately.
     */
    private val BANNER_MIGRATION_ALLOWED_DIFF_PATHS = setOf(
        "Component.loggingData.componentType",
        "Component.bannerComponent.bannerTitle",
        "Component.bannerComponent.bannerTagline",
        "Component.bannerComponent.bannerSubtitle",
        "Component.bannerComponent.bannerDescription[*]",
        "Component.bannerComponent.bannerDisclaimer",
        "Component.bannerComponent.bannerButton",
    )

    /**
     * Intended legacy-vs-modern diffs tolerated for every [com.faire.proto.data.HeaderComponent] migration:
     * - `loggingData.componentType` — legacy stamps the `LayoutElement` type, modern the `HeaderComponent` class.
     * - `headerComponent.*Element` — modern-only `SDUIText` / `SDUIButton` fields; copy is checked separately.
     * - `headerComponent.buttonListElement` (bare, no index) — `buttonListElement` (field 15) is the
     *   non-deprecated replacement for the legacy `buttonList` (field 5, `repeated ButtonElement`,
     *   `[deprecated = true]`). [SDUIHeaderComponentFactory.createHeaderComponent] populates both
     *   fields (mirroring `buttonListElement` back into the deprecated `buttonList` for backward
     *   compatibility), but legacy code only ever writes `buttonList` and never touches
     *   `buttonListElement`, so the same button data matches on `buttonList` (not allow-listed) while
     *   `buttonListElement` always diverges (0 vs N) whenever the header has any buttons. [ProtoDiffer]
     *   reports this as a list-size diff at the bare path rather than per-element, so the per-element
     *   path alone only covers headers with zero buttons on both sides.
     */
    private val HEADER_MIGRATION_ALLOWED_DIFF_PATHS = setOf(
        "Component.loggingData.componentType",
        "Component.headerComponent.titleElement",
        "Component.headerComponent.taglineElement",
        "Component.headerComponent.subTitleElement",
        "Component.headerComponent.buttonListElement",
        "Component.headerComponent.buttonListElement[*]",
    )

    /**
     * Intended legacy-vs-modern diffs tolerated for every [com.faire.proto.data.MarketBannerComponent]
     * migration. Market banners still use legacy `TextElement` / `ResponsiveTextElement` on both paths,
     * so only `componentType` is allow-listed by default.
     */
    private val MARKET_BANNER_MIGRATION_ALLOWED_DIFF_PATHS = setOf(
        "Component.loggingData.componentType",
    )

    /** Default allow-list for [com.faire.proto.data.HomepageBannerCarouselComponent] migrations. */
    private val HOMEPAGE_BANNER_CAROUSEL_MIGRATION_ALLOWED_DIFF_PATHS = setOf(
        "Component.loggingData.componentType",
    )

    /** Default allow-list for [com.faire.proto.data.BrandReviewBannerComponent] migrations. */
    private val BRAND_REVIEW_BANNER_MIGRATION_ALLOWED_DIFF_PATHS = setOf(
        "Component.loggingData.componentType",
        "Component.loggingData.componentPosition",
    )

    /** Default allow-list for [com.faire.proto.data.GrowWithFaireBannerComponent] migrations. */
    private val GROW_WITH_FAIRE_BANNER_MIGRATION_ALLOWED_DIFF_PATHS = setOf(
        "Component.loggingData.componentType",
    )

    private fun allowedDiffPathsFor(kind: BannerFamilyComponentKind): Set<String> = when (kind) {
        BannerFamilyComponentKind.BANNER -> BANNER_MIGRATION_ALLOWED_DIFF_PATHS
        BannerFamilyComponentKind.HEADER -> HEADER_MIGRATION_ALLOWED_DIFF_PATHS
        BannerFamilyComponentKind.MARKET_BANNER -> MARKET_BANNER_MIGRATION_ALLOWED_DIFF_PATHS
        BannerFamilyComponentKind.HOMEPAGE_BANNER_CAROUSEL -> HOMEPAGE_BANNER_CAROUSEL_MIGRATION_ALLOWED_DIFF_PATHS
        BannerFamilyComponentKind.BRAND_REVIEW_BANNER -> BRAND_REVIEW_BANNER_MIGRATION_ALLOWED_DIFF_PATHS
        BannerFamilyComponentKind.GROW_WITH_FAIRE_BANNER -> GROW_WITH_FAIRE_BANNER_MIGRATION_ALLOWED_DIFF_PATHS
    }

    /**
     * Parity check for a carousel migration: asserts [control] (legacy) and [treatment] (modern) have
     * the same tile tokens (product or brand, in order) and visible copy, then the full [Component]
     * matches except [CAROUSEL_MIGRATION_ALLOWED_DIFF_PATHS] plus [extraAllowedDiffPaths].
     *
     * Precondition: both carousels must be in the same tile order. Pin any per-request shuffle to a
     * no-op in the test (e.g. `standardDeviation = 0`); otherwise reordered tiles surface as diffs.
     */
    fun assertCarouselComponentMigration(
        control: Component,
        treatment: Component,
        extraAllowedDiffPaths: Set<String> = setOf(),
    ) {
        val controlTokens = control.carouselTileTokens()
        val treatmentTokens = treatment.carouselTileTokens()
        if (controlTokens != treatmentTokens) {
            throw AssertionError(
                "Carousel tile tokens differ between control and treatment (order-sensitive): " +
                    "control=$controlTokens treatment=$treatmentTokens",
            )
        }

        val controlCopy = control.carouselCopy()
        val treatmentCopy = treatment.carouselCopy()
        if (controlCopy != treatmentCopy) {
            throw AssertionError(
                "Carousel copy differs across the control/treatment field migration: " +
                    "control=$controlCopy treatment=$treatmentCopy",
            )
        }

        assertEquivalentIgnoringPaths(
            expected = control,
            actual = treatment,
            allowedDiffPaths = CAROUSEL_MIGRATION_ALLOWED_DIFF_PATHS + extraAllowedDiffPaths,
        )
    }

    /**
     * Parity check for a grid migration: same tile tokens (product or brand, in order) and copy, then
     * the full [Component] matches except [GRID_MIGRATION_ALLOWED_DIFF_PATHS] plus
     * [extraAllowedDiffPaths]. Grids aren't reshuffled per request, so no order-pinning is needed.
     * Surfaces with different intended diffs (e.g. no title) call [assertEquivalentIgnoringPaths] with
     * their own allow-list.
     */
    fun assertGridComponentMigration(
        control: Component,
        treatment: Component,
        extraAllowedDiffPaths: Set<String> = setOf(),
    ) {
        val controlTokens = control.gridTileTokens()
        val treatmentTokens = treatment.gridTileTokens()
        if (controlTokens != treatmentTokens) {
            throw AssertionError(
                "Grid tile tokens differ between control and treatment (order-sensitive): " +
                    "control=$controlTokens treatment=$treatmentTokens",
            )
        }

        val controlCopy = control.gridCopy()
        val treatmentCopy = treatment.gridCopy()
        if (controlCopy != treatmentCopy) {
            throw AssertionError(
                "Grid copy differs across the control/treatment field migration: " +
                    "control=$controlCopy treatment=$treatmentCopy",
            )
        }

        assertEquivalentIgnoringPaths(
            expected = control,
            actual = treatment,
            allowedDiffPaths = GRID_MIGRATION_ALLOWED_DIFF_PATHS + extraAllowedDiffPaths,
        )
    }

    /**
     * Parity check for any banner-family [Component] migration ([BannerComponent],
     * [com.faire.proto.data.HeaderComponent], [com.faire.proto.data.MarketBannerComponent],
     * [com.faire.proto.data.HomepageBannerCarouselComponent], [com.faire.proto.data.BrandReviewBannerComponent],
     * [com.faire.proto.data.GrowWithFaireBannerComponent]). Infers the proto kind from [control],
     * compares visible copy (and image URLs for banner/market-banner kinds), then diffs the full
     * [Component] except the kind's default allow-list plus [extraAllowedDiffPaths].
     *
     * Allowed diff paths are tolerated-if-present: a migration that shares its component builder can
     * legitimately produce zero field diffs, so the assertion still passes when control and treatment
     * are an exact match or differ on only a subset of the allow-list.
     */
    fun assertBannerFamilyComponentMigration(
        control: Component,
        treatment: Component,
        extraAllowedDiffPaths: Set<String> = setOf(),
    ) {
        val kind = control.bannerFamilyKind()
            ?: error("Control component has no banner-family proto populated")
        if (treatment.bannerFamilyKind() != kind) {
            throw AssertionError(
                "Banner-family kind mismatch: control=$kind treatment=${treatment.bannerFamilyKind()}",
            )
        }

        val controlCopy = control.bannerFamilyCopyPayload()
        val treatmentCopy = treatment.bannerFamilyCopyPayload()
        if (controlCopy != treatmentCopy) {
            throw AssertionError(
                "$kind copy differs across the control/treatment field migration: " +
                    "control=$controlCopy treatment=$treatmentCopy",
            )
        }

        val controlImages = control.bannerFamilyImageUrls()
        val treatmentImages = treatment.bannerFamilyImageUrls()
        if (controlImages != treatmentImages) {
            throw AssertionError(
                "$kind image URLs differ between control and treatment: " +
                    "control=$controlImages treatment=$treatmentImages",
            )
        }

        assertEquivalentIgnoringPaths(
            expected = control,
            actual = treatment,
            allowedDiffPaths = allowedDiffPathsFor(kind) + extraAllowedDiffPaths,
        )
    }

    /**
     * Asserts two ordered banner-family component stacks are equivalent slot by slot via
     * [assertBannerFamilyComponentMigration].
     */
    fun assertBannerFamilyStackMigration(
        control: List<Component>,
        treatment: List<Component>,
        extraAllowedDiffPaths: Set<String> = setOf(),
    ) {
        if (control.size != treatment.size) {
            throw AssertionError(
                "Banner-family stack sizes differ between control and treatment: " +
                    "control=${control.size} treatment=${treatment.size}",
            )
        }
        control.zip(treatment).forEachIndexed { index, (controlComponent, treatmentComponent) ->
            try {
                assertBannerFamilyComponentMigration(
                    control = controlComponent,
                    treatment = treatmentComponent,
                    extraAllowedDiffPaths = extraAllowedDiffPaths,
                )
            } catch (e: AssertionError) {
                throw AssertionError("Banner-family stack parity failed at index $index: ${e.message}", e)
            }
        }
    }

    /**
     * Parity check for a [com.faire.layout_compiler.LayoutCompiler.getPageTemplate] migration: the
     * legacy path renders a section via the deprecated [com.faire.proto.data.ColumnSection], the
     * template path renders the same section via `PageTemplateDsl`'s `stackSection`, i.e.
     * [LayoutSection] / [StackLayout]. Re-wraps [legacySection]'s components into that
     * `layoutSection`/`stackLayout` shape - copying [templateSection]'s `rowSpacing`, since legacy
     * `ColumnSection` carries no spacing - then diffs via [assertEquivalentIgnoringPaths].
     *
     * Every page-template migration hits this same shape difference, so `Section.loggingData` (legacy
     * has none) is always allow-listed. `Section.style` is NOT allow-listed by default - the
     * template's `stackSection` call must be given the same style the legacy path actually renders
     * (see each compiler's `getPageTemplate`); pass `Section.style` via [extraAllowedDiffPaths] only
     * for a surface where the two are deliberately, verifiably equivalent.
     *
     * Pass [extraAllowedDiffPaths] for any additional surface-specific diffs (e.g. factory-built
     * header/tile shape differences).
     *
     * Precondition: [legacySection] must have `columnSection` populated.
     */
    fun assertSectionEquivalentIgnoringLegacyColumnSectionShape(
        legacySection: Section,
        templateSection: Section,
        extraAllowedDiffPaths: Set<String> = setOf(),
    ) {
        val legacyAsLayoutSection = Section(
            layoutSection = LayoutSection(
                components = legacySection.columnSection!!.components,
                layout = Layout(
                    stackLayout = StackLayout(
                        rowSpacing = templateSection.layoutSection!!.layout?.stackLayout?.rowSpacing,
                    ),
                ),
            ),
            isRequiredForInteractivity = legacySection.isRequiredForInteractivity,
            style = legacySection.style,
        )

        assertEquivalentIgnoringPaths(
            expected = legacyAsLayoutSection,
            actual = templateSection,
            allowedDiffPaths = setOf(
                "Section.loggingData",
            ) + extraAllowedDiffPaths,
        )
    }

    /**
     * Parity check for a [com.faire.layout_compiler.LayoutCompiler.getPageTemplate] migration on a
     * surface that only ever serves [com.faire.proto.data.LayoutElement]s (e.g. logged-out surfaces
     * consumed through [com.faire.layout_compiler.LayoutCompiler.getLayoutElements]) - there is no
     * `Section`/`ColumnSection` vs `LayoutSection`/`StackLayout` shape to reconcile, since
     * `getLayoutElements` flattens the rendered `Component`s down to their embedded
     * `Component.layoutElement` on both the legacy and template paths, discarding `Section` and
     * `Component`-level fields (`style`, `isRequiredForInteractivity`, ...) that never reach the
     * client for this kind of surface. Diffs the two lists element by element via
     * [assertEquivalentIgnoringPaths].
     */
    fun assertLayoutElementsEquivalent(
        legacyElements: List<LayoutElement>,
        templateElements: List<LayoutElement>,
        extraAllowedDiffPaths: Set<String> = setOf(),
    ) {
        if (legacyElements.size != templateElements.size) {
            throw AssertionError(
                "LayoutElement list sizes differ between legacy and template paths: " +
                    "legacy=${legacyElements.size} template=${templateElements.size}",
            )
        }
        legacyElements.zip(templateElements).forEachIndexed { index, (legacyElement, templateElement) ->
            try {
                assertEquivalentIgnoringPaths(
                    expected = legacyElement,
                    actual = templateElement,
                    allowedDiffPaths = extraAllowedDiffPaths,
                )
            } catch (e: AssertionError) {
                throw AssertionError("LayoutElement parity failed at index $index: ${e.message}", e)
            }
        }
    }

    /**
     * Asserts [actual] equals [expected] under [ProtoDiffer], tolerating only [allowedDiffPaths].
     * Fails on any other diff or diff error.
     *
     * [allowedDiffPaths] are tolerated-if-present, not required: the assertion passes when control and
     * treatment are an exact match or differ on only a subset of the allow-list. This keeps migrations
     * that share a component builder (and so legitimately produce no field diffs) green while still
     * failing on any diff outside the allow-list.
     */
    fun <M : Message<*, *>> assertEquivalentIgnoringPaths(
        expected: M,
        actual: M,
        allowedDiffPaths: Set<String>,
    ) {
        val protoDiff = ProtoDiffer.diff(expected, actual)
        val unexpected = protoDiff.diffs.filterNot { canonicalizePath(it.path) in allowedDiffPaths }

        if (unexpected.isNotEmpty() || protoDiff.errors.isNotEmpty()) {
            throw AssertionError(
                buildString {
                    appendLine(
                        "SDUI protos are not equivalent " +
                            "(after ignoring ${allowedDiffPaths.size} allowed path(s)).",
                    )
                    if (unexpected.isNotEmpty()) {
                        appendLine("Unexpected diffs (${unexpected.size}):")
                        unexpected.sortedBy { it.path }.forEach {
                            appendLine("  - ${it.path}: left=${it.leftValue} right=${it.rightValue}")
                        }
                    }
                    if (protoDiff.errors.isNotEmpty()) {
                        appendLine("Diff errors (${protoDiff.errors.size}):")
                        protoDiff.errors.forEach { appendLine("  - ${it.path}: ${it.exception}") }
                    }
                },
            )
        }
    }

    private fun canonicalizePath(path: String): String = LIST_INDEX_REGEX.replace(path, "[*]")
}
