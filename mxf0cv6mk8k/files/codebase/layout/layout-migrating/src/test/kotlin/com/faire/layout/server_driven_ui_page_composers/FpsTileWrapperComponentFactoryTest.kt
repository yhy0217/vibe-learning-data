package com.faire.layout.server_driven_ui_page_composers

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.server_driven_ui_page_composers.FpsTileWrapperComponentFactory.FpsTileWrapperSpec
import com.faire.proto.data.Tile
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.SDUI)
internal class FpsTileWrapperComponentFactoryTest {
    private fun spec(): FpsTileWrapperSpec {
        return FpsTileWrapperSpec(
            tile = Tile(),
            componentName = "TEST_COMPONENT",
            componentContainerDefinition = null,
        )
    }

    @Test
    fun `buildOne wraps the tile and carries the logging identity`() {
        val component = FpsTileWrapperComponentFactory.buildOne(spec = spec(), requestId = "req")

        assertThat(component.tileWrapperComponent!!.tile).isEqualTo(Tile())
        assertThat(component.loggingData!!.componentName).isEqualTo("TEST_COMPONENT")
        assertThat(component.loggingData!!.requestId).isEqualTo("req")
        assertThat(component.loggingData!!.componentType).isEqualTo("TILE_WRAPPER_COMPONENT")
    }

    @Test
    fun `buildOne defaults isRequiredForInteractivity to false`() {
        val component = FpsTileWrapperComponentFactory.buildOne(spec = spec(), requestId = "req")

        assertThat(component.isRequiredForInteractivity).isFalse()
    }

    @Test
    fun `buildOne carries the impression path into the logging data`() {
        val component = FpsTileWrapperComponentFactory.buildOne(
            spec = spec().copy(impressionPath = "/api/test/path"),
            requestId = "req",
        )

        assertThat(component.loggingData!!.impressionPath).isEqualTo("/api/test/path")
    }
}
