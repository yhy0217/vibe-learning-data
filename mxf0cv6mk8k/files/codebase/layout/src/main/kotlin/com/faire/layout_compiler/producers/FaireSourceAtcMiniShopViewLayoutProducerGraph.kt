package com.faire.layout_compiler.producers

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.faire_source_atc_mini_shop.FaireSourceAtcMiniShopProductGridSduiProducerRecommender
import com.faire.producers.api.Dependency
import com.faire.producers.api.ProducerGraph

/**
 * Per-compiler [ViewLayoutProducerGraph] for
 * [com.faire.layout.faire_source_atc_mini_shop.FaireSourceAtcMiniShopLayoutCompiler].
 */
@ProducerGraph
@TagProductArea(ProductArea.FAIRE_SOURCE)
@LayoutCompilerExecutor
@Dependency(BaseLayoutCompilerSubgraph::class)
@Dependency(FaireSourceAtcMiniShopProductGridSduiProducerRecommender::class)
internal interface FaireSourceAtcMiniShopViewLayoutProducerGraph : ViewLayoutProducerGraph
