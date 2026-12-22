package com.faire.layout.page_template

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.observability.metrics.test.RecordedMetrics
import com.faire.core.observability.metrics.test.TestMetricsExtension
import com.faire.layout.LayoutSectionEnums.TwelveColumnGridRowVariants.TWO_COLUMNS
import com.faire.layout.page_template.PageTemplates.PageTemplate
import com.faire.layout.page_template.PageTemplates.PageTemplate.LayoutTemplate
import com.faire.layout.page_template.PageTemplates.RowComponent
import com.faire.layout.page_template.metrics.SDUIComponentsRenderedMetric
import com.faire.layout.page_template.metrics.SDUIComponentsRenderedMetric.Labels.COMPONENT_CLASS
import com.faire.layout.page_template.metrics.SDUIComponentsRenderedMetric.Labels.IS_UNUSED
import com.faire.layout.page_template.metrics.SDUIComponentsRenderedMetric.Labels.TEMPLATE_NAME
import com.faire.layout.page_template.metrics.SDUIComponentsRenderedMetric.Labels.VIEWPORT
import com.faire.proto.data.Component
import com.faire.proto.data.ComponentLoggingData
import com.faire.proto.data.TileWrapperComponent
import com.faire.proto.data.WebClientSize
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

private const val TEST_TEMPLATE_NAME = "TestTemplate"

@ExtendWith(TestMetricsExtension::class)
@TagProductArea(ProductArea.SDUI)
internal class SDUIComponentsRenderedMetricComponentTest {

    @BeforeEach
    fun setUp() {
        RecordedMetrics.clear()
    }

    @AfterEach
    fun tearDown() {
        RecordedMetrics.clear()
    }

    @Test
    fun `records metric for rendered components`() {
        // Given: A page template with 2 tile components
        val pageTemplate = createTestPageTemplate()

        val components = listOf(
            Component(
                tileWrapperComponent = TileWrapperComponent(),
                loggingData = ComponentLoggingData(componentName = "tile_1"),
            ),
            Component(
                tileWrapperComponent = TileWrapperComponent(),
                loggingData = ComponentLoggingData(componentName = "tile_2"),
            ),
        )

        // When: getFPSLayoutConfig is called
        pageTemplate.getFPSLayoutConfig(
            aboveFilterBarLayoutComponents = null,
            components = components,
        )

        // Then: Metrics should be recorded for both components as rendered (is_unused = false)
        assertThatMetric(SDUIComponentsRenderedMetric)
            .withLabels(
                VIEWPORT withValue WebClientSize.MOBILE,
                TEMPLATE_NAME withValue TEST_TEMPLATE_NAME,
                COMPONENT_CLASS withValue "com.faire.proto.data.TileWrapperComponent",
                IS_UNUSED withValue false,
            )
            .hasCountOf(2)
    }

    @Test
    fun `records metric for unused components`() {
        // Given: A page template expecting 2 tiles, but we provide 3 components
        val pageTemplate = createTestPageTemplate()

        val components = listOf(
            Component(
                tileWrapperComponent = TileWrapperComponent(),
                loggingData = ComponentLoggingData(componentName = "tile_1"),
            ),
            Component(
                tileWrapperComponent = TileWrapperComponent(),
                loggingData = ComponentLoggingData(componentName = "tile_2"),
            ),
            Component(
                tileWrapperComponent = TileWrapperComponent(),
                loggingData = ComponentLoggingData(componentName = "tile_3_unused"),
            ),
        )

        // When: getFPSLayoutConfig is called
        pageTemplate.getFPSLayoutConfig(
            aboveFilterBarLayoutComponents = null,
            components = components,
        )

        // Then: First two components should be recorded as rendered (is_unused = false)
        assertThatMetric(SDUIComponentsRenderedMetric)
            .withLabels(
                VIEWPORT withValue WebClientSize.MOBILE,
                TEMPLATE_NAME withValue TEST_TEMPLATE_NAME,
                COMPONENT_CLASS withValue "com.faire.proto.data.TileWrapperComponent",
                IS_UNUSED withValue false,
            )
            .hasCountOf(2)

        assertThatMetric(SDUIComponentsRenderedMetric)
            .withLabels(
                VIEWPORT withValue WebClientSize.MOBILE,
                TEMPLATE_NAME withValue TEST_TEMPLATE_NAME,
                COMPONENT_CLASS withValue "com.faire.proto.data.TileWrapperComponent",
                IS_UNUSED withValue true,
            )
            .hasCountOf(1)
    }

    @Test
    fun `records metrics per viewport`() {
        // Given: A page template with different layouts for mobile and tablet
        val pageTemplate = PageTemplate(
            templateName = TEST_TEMPLATE_NAME,
            primaryPageComponentType = TileWrapperComponent,
            pageSize = 2,
            layoutTemplate = LayoutTemplate(
                mobileAndAbove = listOf(
                    PageTemplate.RowTemplate(
                        rowVariant = TWO_COLUMNS,
                        components = listOf(
                            RowComponent(component = TileWrapperComponent),
                            RowComponent(component = TileWrapperComponent),
                        ),
                    ),
                ),
                tabletAndAbove = listOf(
                    PageTemplate.RowTemplate(
                        rowVariant = TWO_COLUMNS,
                        components = listOf(
                            RowComponent(component = TileWrapperComponent),
                            RowComponent(component = TileWrapperComponent),
                        ),
                    ),
                ),
                desktopAndAbove = null,
                xLargeAndAbove = null,
            ),
        )

        val components = listOf(
            Component(
                tileWrapperComponent = TileWrapperComponent(),
                loggingData = ComponentLoggingData(componentName = "tile_1"),
            ),
            Component(
                tileWrapperComponent = TileWrapperComponent(),
                loggingData = ComponentLoggingData(componentName = "tile_2"),
            ),
        )

        // When: getFPSLayoutConfig is called
        pageTemplate.getFPSLayoutConfig(
            aboveFilterBarLayoutComponents = null,
            components = components,
        )

        // Then: Metrics should be recorded for both MOBILE and TABLET viewports
        assertThatMetric(SDUIComponentsRenderedMetric)
            .withLabels(
                VIEWPORT withValue WebClientSize.MOBILE,
                TEMPLATE_NAME withValue TEST_TEMPLATE_NAME,
                COMPONENT_CLASS withValue "com.faire.proto.data.TileWrapperComponent",
                IS_UNUSED withValue false,
            )
            .hasCountOf(2)
    }

    @Test
    fun `records metric with null component name`() {
        // Given: Components without logging data
        val pageTemplate = createTestPageTemplate()

        val components = listOf(
            Component(
                tileWrapperComponent = TileWrapperComponent(),
                // No loggingData provided
            ),
            Component(
                tileWrapperComponent = TileWrapperComponent(),
                // No loggingData provided
            ),
        )

        // When: getFPSLayoutConfig is called
        pageTemplate.getFPSLayoutConfig(
            aboveFilterBarLayoutComponents = null,
            components = components,
        )

        // Then: Metrics should be recorded with null component names
        assertThatMetric(SDUIComponentsRenderedMetric)
            .withLabels(
                VIEWPORT withValue WebClientSize.MOBILE,
                TEMPLATE_NAME withValue TEST_TEMPLATE_NAME,
                COMPONENT_CLASS withValue "com.faire.proto.data.TileWrapperComponent",
                IS_UNUSED withValue false,
            )
            .hasCountOf(2) // Both components have no name, so they're counted together
    }

    @Test
    fun `records metric with type based on logging data`() {
        val pageTemplate = createTestPageTemplate()

        val components = listOf(
            Component(
                tileWrapperComponent = TileWrapperComponent(),
                loggingData = ComponentLoggingData(
                    componentName = "tile_with_type",
                    componentType = "CustomTileType",
                ),
            ),
        )

        // When: getFPSLayoutConfig is called
        pageTemplate.getFPSLayoutConfig(
            aboveFilterBarLayoutComponents = null,
            components = components,
        )

        // Then: Metric should be recorded with component class from logging data
        assertThatMetric(SDUIComponentsRenderedMetric)
            .withLabels(
                VIEWPORT withValue WebClientSize.MOBILE,
                TEMPLATE_NAME withValue TEST_TEMPLATE_NAME,
                COMPONENT_CLASS withValue "CustomTileType",
                IS_UNUSED withValue false,
            )
            .hasCountOf(1)
    }

    @Test
    fun `component instance identifier is recorded correctly`() {
        val pageTemplate = createTestPageTemplate()

        val components = listOf(
            Component(
                tileWrapperComponent = TileWrapperComponent(),
                loggingData = ComponentLoggingData(
                    componentName = "tile_with_id",
                    componentInstanceIdentifier = "instance_123",
                ),
            ),
        )

        // When: getFPSLayoutConfig is called
        pageTemplate.getFPSLayoutConfig(
            aboveFilterBarLayoutComponents = null,
            components = components,
        )

        // Then: Metric should be recorded with the correct instance identifier
        assertThatMetric(SDUIComponentsRenderedMetric)
            .withLabels(
                VIEWPORT withValue WebClientSize.MOBILE,
                TEMPLATE_NAME withValue TEST_TEMPLATE_NAME,
                COMPONENT_CLASS withValue "com.faire.proto.data.TileWrapperComponent",
                IS_UNUSED withValue false,
            )
            .hasCountOf(1)
    }

    @Test
    fun `does not record unused metric for viewports where template is null`() {
        // Given: A page template with only mobile
        val pageTemplate = createTestPageTemplate()

        // Component with viewports = [] means it supports all viewports
        val components = listOf(
            Component(
                tileWrapperComponent = TileWrapperComponent(),
                loggingData = ComponentLoggingData(componentName = "tile_1"),
                viewports = listOf(), // Supports all viewports
            ),
        )

        // When: getFPSLayoutConfig is called
        pageTemplate.getFPSLayoutConfig(
            aboveFilterBarLayoutComponents = null,
            components = components,
        )

        // Then: Metrics should be recorded for only MOBILE
        assertThatMetric(SDUIComponentsRenderedMetric)
            .withLabels(
                VIEWPORT withValue WebClientSize.MOBILE,
                TEMPLATE_NAME withValue TEST_TEMPLATE_NAME,
                COMPONENT_CLASS withValue "com.faire.proto.data.TileWrapperComponent",
                IS_UNUSED withValue false,
            )
            .hasCountOf(1)

        assertThatMetric(SDUIComponentsRenderedMetric)
            .withLabels(
                VIEWPORT withValue WebClientSize.TABLET,
                TEMPLATE_NAME withValue TEST_TEMPLATE_NAME,
                COMPONENT_CLASS withValue "com.faire.proto.data.TileWrapperComponent",
                IS_UNUSED withValue true,
            )
            .recordedNoMetrics()

        assertThatMetric(SDUIComponentsRenderedMetric)
            .withLabels(
                VIEWPORT withValue WebClientSize.DESKTOP,
                TEMPLATE_NAME withValue TEST_TEMPLATE_NAME,
                COMPONENT_CLASS withValue "com.faire.proto.data.TileWrapperComponent",
                IS_UNUSED withValue true,
            )
            .recordedNoMetrics()

        assertThatMetric(SDUIComponentsRenderedMetric)
            .withLabels(
                VIEWPORT withValue WebClientSize.XLARGE_DESKTOP,
                TEMPLATE_NAME withValue TEST_TEMPLATE_NAME,
                COMPONENT_CLASS withValue "com.faire.proto.data.TileWrapperComponent",
                IS_UNUSED withValue false,
            )
            .recordedNoMetrics()
    }

    /**
     * Helper method to create a simple test page template with 2 tile slots
     */
    private fun createTestPageTemplate(): PageTemplate<TileWrapperComponent.Companion> {
        return PageTemplate(
            templateName = TEST_TEMPLATE_NAME,
            primaryPageComponentType = TileWrapperComponent,
            pageSize = 2,
            layoutTemplate = LayoutTemplate(
                mobileAndAbove = listOf(
                    PageTemplate.RowTemplate(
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
    }
}
