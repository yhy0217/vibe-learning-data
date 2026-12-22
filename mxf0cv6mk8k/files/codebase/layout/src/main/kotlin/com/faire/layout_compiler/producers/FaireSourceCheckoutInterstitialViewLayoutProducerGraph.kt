package com.faire.layout_compiler.producers

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.faire_source_checkout_interstitial.FaireSourceCheckoutInterstitialProductGridSduiProducerRecommender
import com.faire.producers.api.Dependency
import com.faire.producers.api.ProducerGraph

/**
 * Per-compiler [ViewLayoutProducerGraph] for
 * [com.faire.layout.faire_source_checkout_interstitial.FaireSourceCheckoutInterstitialLayoutCompiler].
 */
@ProducerGraph
@TagProductArea(ProductArea.FAIRE_SOURCE)
@LayoutCompilerExecutor
@Dependency(BaseLayoutCompilerSubgraph::class)
@Dependency(FaireSourceCheckoutInterstitialProductGridSduiProducerRecommender::class)
internal interface FaireSourceCheckoutInterstitialViewLayoutProducerGraph : ViewLayoutProducerGraph
