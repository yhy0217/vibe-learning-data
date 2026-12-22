package com.faire.layout.brand_page

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.CoreLayoutSetting.BRAND_PAGE_GRID_SDUI_ENABLED_260706
import com.faire.layout.LayoutBrandPageSettings.BRAND_PAGE_GRID_INFINITE_SCROLL_260827
import com.faire.proto.data.Action
import com.faire.proto.data.AssignSettingAction
import com.faire.proto.data.Component
import com.faire.proto.data.Tile
import com.faire.proto.data.TileLoggingData
import com.faire.proto.data.TileWrapperComponent
import com.faire.settings.definitions.SettingsFrameworkMetadata.SettingValueVisibility
import com.faire.test.Requirement
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BRAND_PAGE)
internal class BrandPageInfiniteScrollAssignmentResolverTest {
    @Test
    @Requirement("BPIS-24")
    fun `assigns infinite scroll on the 60th product tile when page 1 holds 60 tiles`() {
        val result = assign(components = tileComponents(count = 60), pageNumber = 1L, pageSize = 60L, isMobileWeb = false)

        assertThat(result.dropLast(1).flatMap { it.onView }).isEmpty()
        assertThat(result.last().onView.map { it.assignSetting }).containsExactly(
            AssignSettingAction(settingName = BRAND_PAGE_GRID_INFINITE_SCROLL_260827.name),
        )
        assertThat(result.last().onView.map { it.assignSetting!!.settingName })
            .doesNotContain(BRAND_PAGE_GRID_SDUI_ENABLED_260706.name)
    }

    @Test
    @Requirement("BPIS-24")
    fun `assigns on the 60th tile overall when it ends a smaller page`() {
        val result = assign(components = tileComponents(count = 20), pageNumber = 3L, pageSize = 20L, isMobileWeb = false)

        assertThat(result.dropLast(1).flatMap { it.onView }).isEmpty()
        assertThat(result.last().onView.map { it.assignSetting!!.settingName })
            .containsExactly(BRAND_PAGE_GRID_INFINITE_SCROLL_260827.name)
    }

    @Test
    @Requirement("BPIS-24")
    fun `assigns on the 60th tile overall when it falls inside a page`() {
        val result = assign(components = tileComponents(count = 21), pageNumber = 3L, pageSize = 21L, isMobileWeb = false)

        assertThat(result.flatMap { it.onView }).hasSize(1)
        assertThat(result[17].onView.map { it.assignSetting!!.settingName })
            .containsExactly(BRAND_PAGE_GRID_INFINITE_SCROLL_260827.name)
    }

    @Test
    @Requirement("BPIS-24")
    fun `does not assign on a page that ends before the 60th tile`() {
        val tiles = tileComponents(count = 10)

        assertThat(assign(components = tiles, pageNumber = 1L, pageSize = 10L, isMobileWeb = false)).isEqualTo(tiles)
    }

    @Test
    @Requirement("BPIS-24")
    fun `does not assign on pages after the 60th tile`() {
        val tiles = tileComponents(count = 60)

        assertThat(assign(components = tiles, pageNumber = 2L, pageSize = 60L, isMobileWeb = false)).isEqualTo(tiles)
    }

    @Test
    @Requirement("BPIS-24")
    fun `does not assign when the catalog ends before the 60th tile`() {
        val tiles = tileComponents(count = 12)

        assertThat(assign(components = tiles, pageNumber = 1L, pageSize = 60L, isMobileWeb = false)).isEqualTo(tiles)
    }

    @Test
    @Requirement("BPIS-24")
    fun `preserves existing onView actions on the 60th tile`() {
        val existing = Action(assignSetting = AssignSettingAction(settingName = "existing_setting"))
        val tiles = tileComponents(count = 59) + tileComponent("p60").copy(onView = listOf(existing))

        val result = assign(components = tiles, pageNumber = 1L, pageSize = 60L, isMobileWeb = false)

        assertThat(result.last().onView.map { it.assignSetting!!.settingName }).containsExactly(
            "existing_setting",
            BRAND_PAGE_GRID_INFINITE_SCROLL_260827.name,
        )
    }

    @Test
    @Requirement("BPIS-24")
    fun `assigns on the 20th tile on mobile web`() {
        val result = assign(
            components = tileComponents(count = 20),
            pageNumber = 1L,
            pageSize = 20L,
            isMobileWeb = true,
        )

        assertThat(result.dropLast(1).flatMap { it.onView }).isEmpty()
        assertThat(result.last().onView.map { it.assignSetting!!.settingName })
            .containsExactly(BRAND_PAGE_GRID_INFINITE_SCROLL_260827.name)
    }

    @Test
    @Requirement("BPIS-24")
    fun `assigns on the 20th tile on mobile web when the page holds more than 20 tiles`() {
        val result = assign(
            components = tileComponents(count = 60),
            pageNumber = 1L,
            pageSize = 60L,
            isMobileWeb = true,
        )

        assertThat(result.flatMap { it.onView }).hasSize(1)
        assertThat(result[19].onView.map { it.assignSetting!!.settingName })
            .containsExactly(BRAND_PAGE_GRID_INFINITE_SCROLL_260827.name)
    }

    @Test
    @Requirement("BPIS-24")
    fun `does not assign on mobile web pages after the 20th tile`() {
        val tiles = tileComponents(count = 20)

        assertThat(assign(components = tiles, pageNumber = 2L, pageSize = 20L, isMobileWeb = true)).isEqualTo(tiles)
    }

    @Test
    @Requirement("BPIS-24")
    fun `does not assign on mobile web when the catalog ends before the 20th tile`() {
        val tiles = tileComponents(count = 12)

        assertThat(assign(components = tiles, pageNumber = 1L, pageSize = 20L, isMobileWeb = true)).isEqualTo(tiles)
    }

    @Test
    fun `returns empty when there are no tiles`() {
        assertThat(assign(components = listOf(), pageNumber = 1L, pageSize = 60L, isMobileWeb = false)).isEmpty()
    }

    @Test
    @Requirement("BPIS-24")
    fun `infinite scroll experiment is public so the assignment tile AssignSettingAction can record`() {
        assertThat(BRAND_PAGE_GRID_INFINITE_SCROLL_260827.metadata.valueVisibility)
            .isEqualTo(SettingValueVisibility.PUBLIC)
    }

    private fun assign(
        components: List<Component>,
        pageNumber: Long,
        pageSize: Long,
        isMobileWeb: Boolean,
    ): List<Component> {
        return BrandPageInfiniteScrollAssignmentResolver.assignOnAssignmentTile(
            components = components,
            pageNumber = pageNumber,
            pageSize = pageSize,
            isMobileWeb = isMobileWeb,
        )
    }

    private fun tileComponents(count: Int): List<Component> = List(count) { tileComponent("p${it + 1}") }

    private fun tileComponent(productToken: String): Component {
        return Component(
            tileWrapperComponent = TileWrapperComponent(
                tile = Tile(loggingData = TileLoggingData(instanceIdentifier = productToken)),
            ),
        )
    }
}
