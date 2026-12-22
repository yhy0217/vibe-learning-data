package com.faire.layout.page_template

import com.faire.api.isIllegalArgumentException
import com.faire.core.env.FakeEnv
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestAppender.LogData
import com.faire.core.logging.TestErrorAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.layout.LayoutSectionEnums.ComponentWidths.FULL_WIDTH
import com.faire.layout.LayoutSectionEnums.TwelveColumnGridRowVariants.ONE_COLUMN
import com.faire.layout.LayoutSectionEnums.TwelveColumnGridRowVariants.TWO_COLUMNS
import com.faire.layout.page_template.PageTemplates.Companion.alertBannerRow
import com.faire.layout.page_template.PageTemplates.Companion.messagingBannerRow
import com.faire.layout.page_template.PageTemplates.Companion.oneColumnRow
import com.faire.layout.page_template.PageTemplates.Companion.threeColumnRow
import com.faire.layout.page_template.PageTemplates.Companion.twoColumnRow
import com.faire.layout.page_template.PageTemplates.PageTemplate
import com.faire.layout.page_template.PageTemplates.PageTemplate.LayoutTemplate
import com.faire.layout.page_template.PageTemplates.PageTemplate.RowTemplate
import com.faire.layout.page_template.PageTemplates.RowComponent
import com.faire.layout.server_driven_ui_converters.utils.SDUIMessagingBannerFactory
import com.faire.proto.data.AlertBannerComponent
import com.faire.proto.data.CarouselComponent
import com.faire.proto.data.Component
import com.faire.proto.data.ComponentLoggingData
import com.faire.proto.data.ResponsiveComponentLayoutConfig
import com.faire.proto.data.ResponsiveComponentLayoutConfigs
import com.faire.proto.data.TileWrapperComponent
import com.faire.proto.data.WebClientSize
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.SDUI)
internal class PageTemplatesTest {
    private val tile = Component(tileWrapperComponent = TileWrapperComponent())

    private val cappedTemplate = PageTemplate(
        templateName = "TestTemplate",
        primaryPageComponentType = TileWrapperComponent,
        pageSize = 3,
        pageSizeByViewport = mapOf(WebClientSize.MOBILE to 2),
        layoutTemplate = LayoutTemplate(
            mobileAndAbove = listOf(
                RowTemplate(
                    rowVariant = TWO_COLUMNS,
                    components = listOf(
                        RowComponent(component = TileWrapperComponent),
                        RowComponent(component = TileWrapperComponent),
                    ),
                ),
            ),
            tabletAndAbove = null,
            desktopAndAbove = null,
            xLargeAndAbove = null,
        ),
    )

    @BeforeEach
    fun setUp() {
        TestErrorAppender.reset()
        Logger.setInstances(
            FakeEnv(),
            TestClock(),
            null,
            setOf(TestErrorAppender.getFactory()),
            null,
        )
    }

    @AfterEach
    fun tearDown() {
        TestErrorAppender.reset()
    }

    @Test
    fun `surplus primary components are exempt when the capped viewport filled every primary slot`() {
        val exempts = cappedTemplate.exemptsOverflowPrimaryComponents(
            viewport = WebClientSize.MOBILE,
            components = listOf(tile, tile, tile),
            usedComponentIndices = setOf(0, 1),
        )

        assertThat(exempts).isTrue()
    }

    @Test
    fun `an unfilled primary slot exempts nothing, so a slot-match miss still reports`() {
        val exempts = cappedTemplate.exemptsOverflowPrimaryComponents(
            viewport = WebClientSize.MOBILE,
            components = listOf(tile, tile, tile),
            usedComponentIndices = setOf(0),
        )

        assertThat(exempts).isFalse()
    }

    @Test
    fun `page size counts only primary tile slots`() {
        val template = pageTemplate(
            pageSize = 2,
            layoutTemplate = LayoutTemplate(
                mobileAndAbove = listOf(nonPrimaryTileRow(columns = 2), twoColumnRow),
                tabletAndAbove = null,
                desktopAndAbove = null,
                xLargeAndAbove = null,
            ),
        )

        assertThat(
            template.layoutTemplate.mobileAndAbove!!.sumOf {
                it.countPrimaryPageComponentType(RowComponent.Type.TILE_WRAPPER)
            },
        ).isEqualTo(template.pageSize)
    }

    @Test
    fun `a named tile row counts toward page size unless it is flagged non primary`() {
        val namedTileRow = RowTemplate(
            rowVariant = TWO_COLUMNS,
            components = List(2) { RowComponent(component = TileWrapperComponent, componentNamePrefix = "TOP_PICKS") },
        )

        assertThatThrownBy {
            pageTemplate(
                pageSize = 2,
                layoutTemplate = LayoutTemplate(
                    mobileAndAbove = listOf(namedTileRow, twoColumnRow),
                    tabletAndAbove = null,
                    desktopAndAbove = null,
                    xLargeAndAbove = null,
                ),
            )
        }.isIllegalArgumentException(
            "The sum of the columns in all rows must be same as the page size, 2: " +
                "[[TILE_WRAPPER, TILE_WRAPPER], [TILE_WRAPPER, TILE_WRAPPER]]",
        )
    }

    @Test
    fun `primary slots skip components that a non primary slot matches`() {
        val layout = LayoutTemplate(
            mobileAndAbove = null,
            tabletAndAbove = null,
            desktopAndAbove = listOf(nonPrimaryTileRow(columns = 1), twoColumnRow),
            xLargeAndAbove = null,
        )
        val template = pageTemplate(pageSize = 2, layoutTemplate = layout)
        val components = listOf(
            namedTile("TOP_PICKS_1"),
            namedTile("TOP_PICKS_2"),
            namedTile("PRIMARY_1"),
            namedTile("PRIMARY_2"),
        )

        val layoutConfig = template.computeLayoutConfig(components = components, template = layout)

        assertThat(layoutConfig.desktopAndAbove.map { it.componentIndex }).containsExactly(0, 2, 3)
    }

    @Test
    fun `above filter placement matches AlertBanner and MessagingBanner independently`() {
        val template = PageTemplate(
            templateName = "TestTemplate",
            primaryPageComponentType = TileWrapperComponent,
            pageSize = 1,
            aboveFilterLayoutTemplate = LayoutTemplate(
                mobileAndAbove = listOf(alertBannerRow, messagingBannerRow),
                tabletAndAbove = null,
                desktopAndAbove = null,
                xLargeAndAbove = null,
            ),
            layoutTemplate = LayoutTemplate(
                mobileAndAbove = listOf(oneColumnRow),
                tabletAndAbove = null,
                desktopAndAbove = null,
                xLargeAndAbove = null,
            ),
        )
        val alert = Component(alertBannerComponent = AlertBannerComponent())
        val messaging = Component(
            messagingBannerComponent = SDUIMessagingBannerFactory.buildBanner(
                variant = SDUIMessagingBannerFactory.VariantSpec.VariantNeutral(),
            ),
        )

        val both = template.getFPSLayoutConfig(
            aboveFilterBarLayoutComponents = listOf(alert, messaging),
            components = listOf(tile),
        )
        assertThat(both.aboveFilterLayoutConfig!!.mobileAndAbove).containsExactly(
            fullWidthSlot(componentIndex = 0),
            fullWidthSlot(componentIndex = 1),
        )

        val messagingOnly = template.getFPSLayoutConfig(
            aboveFilterBarLayoutComponents = listOf(messaging),
            components = listOf(tile),
        )
        assertThat(messagingOnly.aboveFilterLayoutConfig!!.mobileAndAbove).containsExactly(
            fullWidthSlot(componentIndex = 0),
        )

        val alertOnly = template.getFPSLayoutConfig(
            aboveFilterBarLayoutComponents = listOf(alert),
            components = listOf(tile),
        )
        assertThat(alertOnly.aboveFilterLayoutConfig!!.mobileAndAbove).containsExactly(
            fullWidthSlot(componentIndex = 0),
        )
    }

    @Test
    fun `logs once when a component is unreferenced by every viewport`() {
        val template = pageTemplate(
            pageSize = 2,
            layoutTemplate = LayoutTemplate(
                mobileAndAbove = listOf(twoColumnRow),
                tabletAndAbove = listOf(twoColumnRow),
                desktopAndAbove = listOf(twoColumnRow),
                xLargeAndAbove = listOf(twoColumnRow),
            ),
        )

        template.getFPSLayoutConfig(
            aboveFilterBarLayoutComponents = null,
            components = listOf(namedTile("tile_1"), namedTile("tile_2"), namedTile("tile_3")),
        )

        with(unusedComponentLogs()) {
            assertThat(this).hasSize(1)
            assertThat(single().metadata["component_name"]).isEqualTo("tile_3")
        }
    }

    @Test
    fun `does not log when a component is unused on some viewports but referenced on another`() {
        val template = pageTemplate(
            pageSize = 3,
            pageSizeByViewport = mapOf(WebClientSize.MOBILE to 2),
            layoutTemplate = LayoutTemplate(
                mobileAndAbove = listOf(twoColumnRow),
                tabletAndAbove = listOf(threeColumnRow),
                desktopAndAbove = listOf(threeColumnRow),
                xLargeAndAbove = listOf(threeColumnRow),
            ),
        )

        template.getFPSLayoutConfig(
            aboveFilterBarLayoutComponents = null,
            components = listOf(namedTile("tile_1"), namedTile("tile_2"), namedTile("tile_3")),
        )

        assertThat(unusedComponentLogs()).isEmpty()
    }

    @Test
    fun `event 2 ships no event 1 components and can point at an event 1 carousel`() {
        val carouselRow = RowTemplate(
            rowVariant = ONE_COLUMN,
            components = listOf(RowComponent(CarouselComponent, "IRRELEVANCE")),
        )
        val event1Template = LayoutTemplate(
            mobileAndAbove = listOf(twoColumnRow, carouselRow),
            tabletAndAbove = listOf(twoColumnRow, carouselRow),
            desktopAndAbove = listOf(twoColumnRow),
            xLargeAndAbove = listOf(twoColumnRow),
        )
        val event2Template = LayoutTemplate(
            mobileAndAbove = listOf(),
            tabletAndAbove = listOf(),
            desktopAndAbove = listOf(twoColumnRow, carouselRow),
            xLargeAndAbove = listOf(twoColumnRow, carouselRow),
        )
        val template = pageTemplate(pageSize = 2, layoutTemplate = event1Template)
        val event1Components = listOf(namedTile("tile_1"), namedTile("tile_2"), namedCarousel("IRRELEVANCE"))
        val event2Components = listOf(namedTile("tile_3"), namedTile("tile_4"), namedTile("tile_unused"))

        assertThat(event1Components.map { it.loggingData!!.componentName })
            .doesNotContainAnyElementsOf(event2Components.map { it.loggingData!!.componentName })

        val event1Layout = template.computeLayoutConfig(
            components = event1Components,
            template = event1Template,
        )
        assertThat(event1Layout.mobileAndAbove).containsExactly(
            ResponsiveComponentLayoutConfig(componentWidth = TWO_COLUMNS.columnWidths[0].width, componentIndex = 0),
            ResponsiveComponentLayoutConfig(componentWidth = TWO_COLUMNS.columnWidths[1].width, componentIndex = 1),
            fullWidthSlot(componentIndex = 2),
        )
        assertThat(event1Layout.desktopAndAbove.map { it.componentIndex }).containsExactly(0, 1)

        val event2Layout = template.computeLayoutConfig(
            components = event2Components,
            template = event2Template,
            priorComponents = event1Components,
        )
        assertThat(event2Layout.desktopAndAbove).containsExactly(
            ResponsiveComponentLayoutConfig(componentWidth = TWO_COLUMNS.columnWidths[0].width, componentIndex = 3),
            ResponsiveComponentLayoutConfig(componentWidth = TWO_COLUMNS.columnWidths[1].width, componentIndex = 4),
            fullWidthSlot(componentIndex = 2),
        )
        assertThat(event2Layout.desktopAndAbove.map { it.componentIndex!! })
            .anyMatch { it < event1Components.size }

        template.recordComponentUsage(
            components = event1Components + event2Components,
            layoutConfigs = ResponsiveComponentLayoutConfigs(
                mobileAndAbove = event1Layout.mobileAndAbove + event2Layout.mobileAndAbove,
                tabletAndAbove = event1Layout.tabletAndAbove + event2Layout.tabletAndAbove,
                desktopAndAbove = event1Layout.desktopAndAbove + event2Layout.desktopAndAbove,
                xLargeAndAbove = event1Layout.xLargeAndAbove + event2Layout.xLargeAndAbove,
            ),
        )
        with(unusedComponentLogs()) {
            assertThat(this).hasSize(1)
            assertThat(single().metadata["component_name"]).isEqualTo("tile_unused")
        }
    }

    @Test
    fun `streamed non primary tile slot resolves to a component from an earlier event`() {
        val layout = LayoutTemplate(
            mobileAndAbove = null,
            tabletAndAbove = null,
            desktopAndAbove = listOf(nonPrimaryTileRow(columns = 1), twoColumnRow),
            xLargeAndAbove = null,
        )
        val template = pageTemplate(pageSize = 2, layoutTemplate = layout)
        val event1Components = listOf(namedTile("TOP_PICKS_1"), namedTile("PRIMARY_1"), namedTile("PRIMARY_2"))
        val event2Components = listOf(namedTile("PRIMARY_3"), namedTile("PRIMARY_4"))

        val event2Layout = template.computeLayoutConfig(
            components = event2Components,
            template = layout,
            priorComponents = event1Components,
        )

        assertThat(event2Layout.desktopAndAbove.map { it.componentIndex }).containsExactly(0, 3, 4)
    }

    @Test
    fun `streamed component usage is recorded once over joined components and layouts`() {
        val carouselRow = RowTemplate(
            rowVariant = ONE_COLUMN,
            components = listOf(RowComponent(CarouselComponent, "IRRELEVANCE")),
        )
        val event1Template = LayoutTemplate(
            mobileAndAbove = listOf(twoColumnRow),
            tabletAndAbove = null,
            desktopAndAbove = listOf(twoColumnRow),
            xLargeAndAbove = null,
        )
        val event2Template = LayoutTemplate(
            mobileAndAbove = listOf(),
            tabletAndAbove = null,
            desktopAndAbove = listOf(twoColumnRow, carouselRow),
            xLargeAndAbove = null,
        )
        val template = pageTemplate(pageSize = 2, layoutTemplate = event1Template)
        val desktopOnlyCarousel = namedCarousel("IRRELEVANCE").copy(viewports = listOf(WebClientSize.DESKTOP))
        val event1Components = listOf(namedTile("tile_1"), namedTile("tile_2"), desktopOnlyCarousel)
        val event2Components = listOf(namedTile("tile_3"), namedTile("tile_4"))

        val event1Layout = template.computeLayoutConfig(
            components = event1Components,
            template = event1Template,
        )
        val event2Layout = template.computeLayoutConfig(
            components = event2Components,
            template = event2Template,
            priorComponents = event1Components,
        )
        assertThat(unusedComponentLogs()).isEmpty()
        assertThat(event1Layout.desktopAndAbove.map { it.componentIndex }).containsExactly(0, 1)
        assertThat(event2Layout.desktopAndAbove.map { it.componentIndex }).containsExactly(3, 4, 2)

        template.recordComponentUsage(
            components = event1Components + event2Components,
            layoutConfigs = ResponsiveComponentLayoutConfigs(
                mobileAndAbove = event1Layout.mobileAndAbove + event2Layout.mobileAndAbove,
                tabletAndAbove = event1Layout.tabletAndAbove + event2Layout.tabletAndAbove,
                desktopAndAbove = event1Layout.desktopAndAbove + event2Layout.desktopAndAbove,
                xLargeAndAbove = event1Layout.xLargeAndAbove + event2Layout.xLargeAndAbove,
            ),
        )
        assertThat(unusedComponentLogs()).isEmpty()
    }

    private fun pageTemplate(
        pageSize: Int,
        layoutTemplate: LayoutTemplate,
        pageSizeByViewport: Map<WebClientSize, Int>? = null,
    ): PageTemplate<TileWrapperComponent.Companion> {
        return PageTemplate(
            templateName = "TestTemplate",
            primaryPageComponentType = TileWrapperComponent,
            pageSize = pageSize,
            pageSizeByViewport = pageSizeByViewport,
            layoutTemplate = layoutTemplate,
        )
    }

    private fun nonPrimaryTileRow(columns: Int): RowTemplate {
        return RowTemplate(
            rowVariant = if (columns == 1) ONE_COLUMN else TWO_COLUMNS,
            components = List(columns) {
                RowComponent(component = TileWrapperComponent, componentNamePrefix = "TOP_PICKS", isPrimary = false)
            },
        )
    }

    private fun namedTile(name: String): Component {
        return Component(
            tileWrapperComponent = TileWrapperComponent(),
            loggingData = ComponentLoggingData(componentName = name),
        )
    }

    private fun namedCarousel(name: String): Component {
        return Component(
            carouselComponent = CarouselComponent(),
            loggingData = ComponentLoggingData(componentName = name),
        )
    }

    private fun unusedComponentLogs(): List<LogData> {
        return TestErrorAppender.takeLastEntriesContaining { log ->
            log.message.startsWith("Component unused in SDUI Layout")
        }
    }

    private fun fullWidthSlot(componentIndex: Int): ResponsiveComponentLayoutConfig {
        return ResponsiveComponentLayoutConfig(
            componentWidth = FULL_WIDTH.width,
            componentIndex = componentIndex,
        )
    }
}
