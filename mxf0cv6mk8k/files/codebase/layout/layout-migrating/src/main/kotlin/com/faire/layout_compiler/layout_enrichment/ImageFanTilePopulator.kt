package com.faire.layout_compiler.layout_enrichment

import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.RecommenderDataWithImageFanTiles
import com.faire.proto.data.LayoutElementImageFanTile

interface ImageFanTilePopulator {
    fun toLayoutElementImageFanTileMap(
        context: LayoutCompilerContext,
        recommenderData: RecommenderDataWithImageFanTiles,
    ): Map<String, LayoutElementImageFanTile>
}
