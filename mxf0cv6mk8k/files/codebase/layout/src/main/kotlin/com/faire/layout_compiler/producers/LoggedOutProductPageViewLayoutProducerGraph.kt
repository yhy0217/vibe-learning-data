package com.faire.layout_compiler.producers

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.product_page.LoggedOutProductPageMoreFromBrandRecommender
import com.faire.layout.product_page.LoggedOutProductPageRelatedProductsSduiRecommender
import com.faire.producers.api.Dependency
import com.faire.producers.api.ProducerGraph

@ProducerGraph
@TagProductArea(ProductArea.PRODUCT_PAGE)
@LayoutCompilerExecutor
@Dependency(BaseLayoutCompilerSubgraph::class)
@Dependency(LoggedOutProductPageMoreFromBrandRecommender::class)
@Dependency(LoggedOutProductPageRelatedProductsSduiRecommender::class)
internal interface LoggedOutProductPageViewLayoutProducerGraph : ViewLayoutProducerGraph
