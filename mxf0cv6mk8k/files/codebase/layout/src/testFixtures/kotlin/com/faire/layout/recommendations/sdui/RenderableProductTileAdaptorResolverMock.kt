package com.faire.layout.recommendations.sdui

import com.faire.core.session.RetailerSessionData
import com.faire.layout.product_tiles.presentation.LoggedInRenderableProductTileAdaptor
import com.faire.layout.product_tiles.presentation.ProductTileData
import com.faire.layout.product_tiles.presentation.RenderableProductTileAdaptorContext
import com.faire.layout.product_tiles.presentation.RenderableProductTileAdaptorResolver
import com.faire.proto.tiles.presentation.RenderableProductTile
import com.faire.proto.tiles.presentation.RenderableProductTileMetadata
import com.faire.settings.definitions.ExperimentSetting
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify

class RenderableProductTileAdaptorResolverMock(
    private val setting: ExperimentSetting<Boolean, RetailerSessionData>,
) {
    val resolver: RenderableProductTileAdaptorResolver = mockk()

    private val adaptor = mockk<LoggedInRenderableProductTileAdaptor>()
    private val adaptorContexts = mutableListOf<RenderableProductTileAdaptorContext>()

    val capturedAdaptorContexts: List<RenderableProductTileAdaptorContext>
        get() = adaptorContexts

    init {
        stubGate(adaptorWhenRead = null)
        every { adaptor.adapt(any(), capture(adaptorContexts)) } answers {
            RenderableProductTile(
                metadata = RenderableProductTileMetadata(productToken = firstArg<ProductTileData>().product!!.token),
            )
        }
    }

    fun enable() {
        stubGate(adaptorWhenRead = adaptor)
    }

    fun verifyGateNeverRead() {
        verify(exactly = 0) { resolver.getRenderableTileAdaptorOrNull(any(), any()) }
        verify(exactly = 0) { resolver.getRetailerSettingRenderableTileAdaptorOrNull(any(), any()) }
    }

    private fun stubGate(adaptorWhenRead: LoggedInRenderableProductTileAdaptor?) {
        every {
            resolver.getRenderableTileAdaptorOrNull(retailerSessionData = any(), setting = setting)
        } returns adaptorWhenRead
        every {
            resolver.getRetailerSettingRenderableTileAdaptorOrNull(sessionData = any(), setting = setting)
        } returns adaptorWhenRead
    }
}
