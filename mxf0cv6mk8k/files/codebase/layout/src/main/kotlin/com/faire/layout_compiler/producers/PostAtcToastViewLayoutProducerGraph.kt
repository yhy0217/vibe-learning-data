package com.faire.layout_compiler.producers

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.post_atc_toast.PostAtcToastCompleteYourCartSduiProducerRecommender
import com.faire.producers.api.Dependency
import com.faire.producers.api.ProducerGraph

/**
 * Per-compiler [ViewLayoutProducerGraph] for
 * [com.faire.layout.post_atc_toast.PostAtcToastLayoutCompiler].
 */
@ProducerGraph
@TagProductArea(ProductArea.CART_RECOMMENDATIONS)
@LayoutCompilerExecutor
@Dependency(BaseLayoutCompilerSubgraph::class)
@Dependency(PostAtcToastCompleteYourCartSduiProducerRecommender::class)
internal interface PostAtcToastViewLayoutProducerGraph : ViewLayoutProducerGraph
