package com.faire.product_catalogs

import com.faire.common.test.ResettableFake
import com.faire.layout.product_tiles.presentation.LoggedInRenderableProductTileAdaptor
import com.faire.layout.product_tiles.presentation.ProductTileData
import com.faire.layout.product_tiles.presentation.RenderableProductTileAdaptorContext
import com.faire.proto.tiles.presentation.RenderableProductTile
import io.mockk.every
import io.mockk.mockk
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
class FakeProductCatalogTileAdaptor @Inject constructor() : ResettableFake {
    private val unconfiguredAdapt: (ProductTileData, RenderableProductTileAdaptorContext) -> RenderableProductTile? =
        { _, _ -> error("Unexpected product catalog tile conversion") }

    var adapt: (ProductTileData, RenderableProductTileAdaptorContext) -> RenderableProductTile? = unconfiguredAdapt

    val adaptor: LoggedInRenderableProductTileAdaptor = mockk()

    init {
        reset()
    }

    override fun reset() {
        adapt = unconfiguredAdapt
        every { adaptor.adapt(any(), any()) } answers { adapt(firstArg(), secondArg()) }
    }
}
