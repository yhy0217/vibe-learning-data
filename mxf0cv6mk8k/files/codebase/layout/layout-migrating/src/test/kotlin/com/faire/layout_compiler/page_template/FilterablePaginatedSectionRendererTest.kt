package com.faire.layout_compiler.page_template

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout_compiler.ComponentRecommender
import com.faire.layout_compiler.ComponentType
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.RecommenderData
import com.faire.layout_compiler.TileBatch
import com.faire.layout_compiler.layout_calculator.LayoutCalculatorContext
import com.faire.proto.data.Action
import com.faire.proto.data.Component
import com.faire.proto.data.ComponentLoggingData
import com.faire.proto.data.ContentWidth
import com.faire.proto.data.FilterablePaginatedSection
import com.faire.proto.data.NavigateAction
import com.faire.proto.data.ResponsiveSpacing
import com.faire.proto.data.SectionStyle
import com.faire.proto.data.Spacing
import com.faire.proto.data.WebClientSize
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val ON_BUTTON_PRESS_LINK = "/load-next-page"

@TagProductArea(ProductArea.SDUI)
internal class FilterablePaginatedSectionRendererTest {

    private object TestSources : RecommenderSource() {
        val grid = source { recommender<FakeGridRecommender>() }
    }

    private fun buildSection(
        isRequiredForInteractivity: Boolean = true,
        style: SectionStyle = SectionStyle(),
        filterBarConfiguration: FilterablePaginatedSection.FilterBarConfiguration? = FilterablePaginatedSection.FilterBarConfiguration(),
        interPageSpacing: ResponsiveSpacing = ResponsiveSpacing(mobileAndAbove = Spacing.XS),
        pageFetchMode: FilterablePaginatedSection.PageFetchMode? = null,
        numRowsRequiredForInteractivityByViewport: Map<WebClientSize, Int> = mapOf(),
    ): TemplateSection.FilterablePaginated = pageTemplate(TestSources) { _, _ ->
        filterablePaginatedSection(
            isRequiredForInteractivity = isRequiredForInteractivity,
            style = style,
            filterBarConfiguration = filterBarConfiguration,
            interPageSpacing = interPageSpacing,
            pageFetchMode = pageFetchMode,
            numRowsRequiredForInteractivityByViewport = numRowsRequiredForInteractivityByViewport,
        )
    }.sectionsBuilder(SourceComponentMap.empty())[0] as TemplateSection.FilterablePaginated

    @Test
    fun `renders section with filterablePaginatedSection set`() {
        val section = buildSection()

        val result = renderFilterablePaginatedSection(section, sectionPosition = 1)

        assertThat(result.filterablePaginatedSection).isNotNull()
    }

    @Test
    fun `section position is recorded in logging data`() {
        val section = buildSection()

        val result = renderFilterablePaginatedSection(section, sectionPosition = 3)

        assertThat(result.loggingData!!.sectionPosition).isEqualTo(3)
    }

    @Test
    fun `isRequiredForInteractivity is passed through`() {
        val required = buildSection(isRequiredForInteractivity = true)
        val notRequired = buildSection(isRequiredForInteractivity = false)

        assertThat(renderFilterablePaginatedSection(required, 1).isRequiredForInteractivity).isTrue()
        assertThat(renderFilterablePaginatedSection(notRequired, 1).isRequiredForInteractivity).isFalse()
    }

    @Test
    fun `style is passed through`() {
        val style = SectionStyle(contentWidth = ContentWidth.DESKTOP_XLARGE)
        val section = buildSection(style = style)

        val result = renderFilterablePaginatedSection(section, sectionPosition = 1)

        assertThat(result.style!!.contentWidth).isEqualTo(ContentWidth.DESKTOP_XLARGE)
    }

    @Test
    fun `filterBarConfiguration is passed through`() {
        val filterBarConfig = FilterablePaginatedSection.FilterBarConfiguration(
            loggingData = ComponentLoggingData(componentName = "FILTER_BAR"),
        )
        val section = buildSection(filterBarConfiguration = filterBarConfig)

        val result = renderFilterablePaginatedSection(section, sectionPosition = 1)

        assertThat(result.filterablePaginatedSection!!.filterBarConfiguration).isEqualTo(filterBarConfig)
    }

    @Test
    fun `null filterBarConfiguration produces no filterBarConfiguration in proto`() {
        val section = buildSection(filterBarConfiguration = null)

        val result = renderFilterablePaginatedSection(section, sectionPosition = 1)

        assertThat(result.filterablePaginatedSection!!.filterBarConfiguration).isNull()
    }

    @Test
    fun `default filterBarConfiguration is empty FilterBarConfiguration`() {
        val section = buildSection()

        val result = renderFilterablePaginatedSection(section, sectionPosition = 1)

        assertThat(result.filterablePaginatedSection!!.filterBarConfiguration).isEqualTo(
            FilterablePaginatedSection.FilterBarConfiguration(),
        )
    }

    @Test
    fun `interPageSpacing is passed through`() {
        val spacing = ResponsiveSpacing(mobileAndAbove = Spacing.S, tabletAndAbove = Spacing.R)
        val section = buildSection(interPageSpacing = spacing)

        val result = renderFilterablePaginatedSection(section, sectionPosition = 1)

        assertThat(result.filterablePaginatedSection!!.interPageSpacing).isEqualTo(spacing)
    }

    @Test
    fun `default interPageSpacing is XS mobileAndAbove`() {
        val section = buildSection()

        val result = renderFilterablePaginatedSection(section, sectionPosition = 1)

        assertThat(result.filterablePaginatedSection!!.interPageSpacing!!.mobileAndAbove).isEqualTo(Spacing.XS)
    }

    @Test
    fun `pageFetchMode defaults to null`() {
        val section = buildSection()

        val result = renderFilterablePaginatedSection(section, sectionPosition = 1)

        assertThat(result.filterablePaginatedSection!!.pageFetchMode).isNull()
    }

    @Test
    fun `automatic pageFetchMode is passed through`() {
        val pageFetchMode = FilterablePaginatedSection.PageFetchMode(
            automatic = FilterablePaginatedSection.PageFetchMode.Automatic(),
        )
        val section = buildSection(pageFetchMode = pageFetchMode)

        val result = renderFilterablePaginatedSection(section, sectionPosition = 1)

        assertThat(result.filterablePaginatedSection!!.pageFetchMode).isEqualTo(pageFetchMode)
    }

    @Test
    fun `onDemand pageFetchMode is passed through`() {
        val pageFetchMode = FilterablePaginatedSection.PageFetchMode(
            onDemand = FilterablePaginatedSection.PageFetchMode.OnDemand(
                onButtonPressAction = listOf(
                    Action(navigate = NavigateAction(link = ON_BUTTON_PRESS_LINK)),
                ),
            ),
        )
        val section = buildSection(pageFetchMode = pageFetchMode)

        val result = renderFilterablePaginatedSection(section, sectionPosition = 1)

        assertThat(result.filterablePaginatedSection!!.pageFetchMode).isEqualTo(pageFetchMode)
    }

    @Test
    fun `numRowsRequiredForInteractivityByViewport is converted to int keys`() {
        val section = buildSection(
            numRowsRequiredForInteractivityByViewport = mapOf(
                WebClientSize.MOBILE to 2,
                WebClientSize.TABLET to 4,
                WebClientSize.DESKTOP to 6,
            ),
        )

        val result = renderFilterablePaginatedSection(section, sectionPosition = 1)

        val numRowsMap = result.filterablePaginatedSection!!.numRowsRequiredForInteractivityByViewport
        assertThat(numRowsMap[1]).isEqualTo(2) // MOBILE
        assertThat(numRowsMap[2]).isEqualTo(4) // TABLET
        assertThat(numRowsMap[3]).isEqualTo(6) // DESKTOP
    }

    @Test
    fun `empty numRowsRequiredForInteractivityByViewport produces empty map`() {
        val section = buildSection(numRowsRequiredForInteractivityByViewport = mapOf())

        val result = renderFilterablePaginatedSection(section, sectionPosition = 1)

        assertThat(result.filterablePaginatedSection!!.numRowsRequiredForInteractivityByViewport).isEmpty()
    }

    private data class FakeRecommenderData(
        override val recommenderClassName: String? = null,
        override val identifier: String? = null,
        override val onClickEventName: String? = null,
        override val type: ComponentType? = null,
    ) : RecommenderData

    private abstract class StubRecommender : ComponentRecommender<FakeRecommenderData, FakeRecommenderData> {
        override fun generate(context: LayoutCalculatorContext, identifier: String): Nothing? = null
        override fun update(context: LayoutCompilerContext, data: FakeRecommenderData): Nothing? = null
        override fun convert(
            context: LayoutCompilerContext,
            data: FakeRecommenderData,
            batch: TileBatch,
        ): List<Component> = listOf<Component>()
    }

    private class FakeGridRecommender : StubRecommender()
}
