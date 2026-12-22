package com.faire.layout_compiler.producers

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.orders.OrdersPageBannerCarouselProducerRecommender
import com.faire.producers.api.Dependency
import com.faire.producers.api.ProducerGraph

/**
 * Per-compiler [ViewLayoutProducerGraph] for [com.faire.layout.orders.OrdersPageLayoutCompiler].
 */
@ProducerGraph
@TagProductArea(ProductArea.RETAILER_ORDER_MANAGEMENT)
@LayoutCompilerExecutor
@Dependency(BaseLayoutCompilerSubgraph::class)
@Dependency(OrdersPageBannerCarouselProducerRecommender::class)
internal interface OrdersPageViewLayoutProducerGraph : ViewLayoutProducerGraph
