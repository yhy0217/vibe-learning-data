package com.faire.layout_compiler.producers

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.pages.cart.CartPageProductsYouMayLikeSduiProducerRecommender
import com.faire.layout.pages.cart.CartPageRecentlyViewedSduiProducerRecommender
import com.faire.producers.api.Dependency
import com.faire.producers.api.ProducerGraph

/**
 * Per-compiler [ViewLayoutProducerGraph] for [com.faire.layout.pages.cart.CartPageLayoutCompiler].
 */
@ProducerGraph
@TagProductArea(ProductArea.CART_RECOMMENDATIONS)
@LayoutCompilerExecutor
@Dependency(BaseLayoutCompilerSubgraph::class)
@Dependency(CartPageRecentlyViewedSduiProducerRecommender::class)
@Dependency(CartPageProductsYouMayLikeSduiProducerRecommender::class)
internal interface CartPageViewLayoutProducerGraph : ViewLayoutProducerGraph
