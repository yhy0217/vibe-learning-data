package com.faire.layout_compiler

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.Component
import com.faire.proto.data.FlowLayout
import com.faire.proto.data.HeaderComponent
import com.faire.proto.data.Layout
import com.faire.proto.data.LayoutSection
import com.faire.proto.data.LeanProductTile
import com.faire.proto.data.RetrievalQuery
import com.faire.proto.data.Section
import com.faire.proto.data.StackLayout
import com.faire.proto.data.Tile
import com.faire.proto.data.TileWrapperComponent
import com.faire.proto.data.ViewLayout
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.RETAILER_LAYOUT_ELEMENTS)
internal class FilteredComponentsResponseConverterTest {
    @Test
    fun `the section beside the flow section becomes aboveFilterBarLayoutComponents and the flow section becomes layoutComponents`() {
        val titleSection = stackSection(headerComponent())
        val flowSection = flowSection(tileComponent("imp-1"), tileComponent("imp-2"))

        val response = FilteredComponentsResponseConverter.convert(
            viewLayout = ViewLayout(content = listOf(titleSection, flowSection)),
            pageNumber = 1,
            pageSize = 30,
            totalResults = 1500,
        )

        assertThat(response.aboveFilterBarLayoutComponents!!.components)
            .isEqualTo(titleSection.layoutSection!!.components)
        assertThat(response.aboveFilterBarLayoutComponents!!.layout!!.stackLayout).isNotNull()
        assertThat(response.layoutComponents!!.components).isEqualTo(flowSection.layoutSection!!.components)
        assertThat(response.layoutComponents!!.layout!!.flowLayout).isNotNull()
        assertThat(response.showFilters).isNull()
    }

    @Test
    fun `aboveFilterBarLayoutComponents is null when the flow section is the only section`() {
        val response = FilteredComponentsResponseConverter.convert(
            viewLayout = ViewLayout(content = listOf(flowSection(tileComponent("imp-1")))),
            pageNumber = 2,
            pageSize = 30,
            totalResults = 1500,
        )

        assertThat(response.aboveFilterBarLayoutComponents).isNull()
        assertThat(response.layoutComponents!!.components).hasSize(1)
    }

    @Test
    fun `paginationData reports the fixed feed size regardless of rendered tile count`() {
        val response = FilteredComponentsResponseConverter.convert(
            viewLayout = ViewLayout(content = listOf(flowSection(tileComponent("imp-1")))),
            pageNumber = 3,
            pageSize = 30,
            totalResults = 1500,
        )

        with(response.paginationData!!) {
            assertThat(pageNumber).isEqualTo(3L)
            assertThat(pageSize).isEqualTo(30L)
            assertThat(pageCount).isEqualTo(50L)
            assertThat(totalResults).isEqualTo(1500L)
        }
    }

    @Test
    fun `retrievalDebugInfoQueries defaults to empty when not passed`() {
        val response = FilteredComponentsResponseConverter.convert(
            viewLayout = ViewLayout(content = listOf(flowSection(tileComponent("imp-1")))),
            pageNumber = 1,
            pageSize = 30,
            totalResults = 1500,
        )

        assertThat(response.retrievalDebugInfoQueries).isEmpty()
    }

    @Test
    fun `retrievalDebugInfoQueries is passed through verbatim when provided`() {
        val queries = listOf(RetrievalQuery(namedQuery = "home_feed_default"))

        val response = FilteredComponentsResponseConverter.convert(
            viewLayout = ViewLayout(content = listOf(flowSection(tileComponent("imp-1")))),
            pageNumber = 1,
            pageSize = 30,
            totalResults = 1500,
            retrievalDebugInfoQueries = queries,
        )

        assertThat(response.retrievalDebugInfoQueries).isEqualTo(queries)
    }

    @Test
    fun `both component fields are null when the view layout has no content`() {
        val response = FilteredComponentsResponseConverter.convert(
            viewLayout = ViewLayout(content = listOf()),
            pageNumber = 51,
            pageSize = 30,
            totalResults = 1500,
        )

        assertThat(response.layoutComponents).isNull()
        assertThat(response.aboveFilterBarLayoutComponents).isNull()
    }

    @Test
    fun `throws when the view layout has more than one flow section`() {
        assertThatThrownBy {
            FilteredComponentsResponseConverter.convert(
                viewLayout = ViewLayout(content = listOf(flowSection(tileComponent("imp-1")), flowSection(tileComponent("imp-2")))),
                pageNumber = 1,
                pageSize = 30,
                totalResults = 1500,
            )
        }.isInstanceOf(IllegalArgumentException::class.java)
    }

    @Test
    fun `throws when the view layout has more than one section beside the flow section`() {
        assertThatThrownBy {
            FilteredComponentsResponseConverter.convert(
                viewLayout = ViewLayout(
                    content = listOf(stackSection(headerComponent()), flowSection(tileComponent("imp-1")), stackSection(headerComponent())),
                ),
                pageNumber = 1,
                pageSize = 30,
                totalResults = 1500,
            )
        }.isInstanceOf(IllegalArgumentException::class.java)
    }

    private fun headerComponent(): Component {
        return Component(headerComponent = HeaderComponent())
    }

    private fun tileComponent(impressionId: String): Component {
        return Component(
            tileWrapperComponent = TileWrapperComponent(
                tile = Tile(
                    productTile = Tile.SduiProductTile(
                        product = LeanProductTile(
                            product = LeanProductTile.LeanProduct(
                                token = "p_$impressionId",
                                impressionId = impressionId,
                            ),
                        ),
                    ),
                ),
            ),
        )
    }

    private fun stackSection(vararg components: Component): Section {
        return Section(
            layoutSection = LayoutSection(
                components = components.toList(),
                layout = Layout(stackLayout = StackLayout()),
            ),
        )
    }

    private fun flowSection(vararg components: Component): Section {
        return Section(
            layoutSection = LayoutSection(
                components = components.toList(),
                layout = Layout(flowLayout = FlowLayout()),
            ),
        )
    }
}
