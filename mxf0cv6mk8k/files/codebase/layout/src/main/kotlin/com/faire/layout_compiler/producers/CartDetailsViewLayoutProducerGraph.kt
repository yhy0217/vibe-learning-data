package com.faire.layout_compiler.producers

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.cart.CartDetailsPageCompleteYourCartSduiProducerRecommender
import com.faire.layout.cart.CartDetailsPageReorderSduiProducerRecommender
import com.faire.producers.api.Dependency
import com.faire.producers.api.ProducerGraph

/**
 * Per-compiler [ViewLayoutProducerGraph] for [com.faire.layout.cart.CartDetailsLayoutCompiler].
 */
@ProducerGraph
@TagProductArea(ProductArea.CART_RECOMMENDATIONS)
@LayoutCompilerExecutor
@Dependency(BaseLayoutCompilerSubgraph::class)
@Dependency(CartDetailsPageReorderSduiProducerRecommender::class)
@Dependency(CartDetailsPageCompleteYourCartSduiProducerRecommender::class)
internal interface CartDetailsViewLayoutProducerGraph : ViewLayoutProducerGraph
