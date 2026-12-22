package com.faire.layout_compiler.producers

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.faire_pay.FairePaySetupCompleteCompleteYourCartProducerRecommender
import com.faire.layout.faire_pay.FairePaySetupCompleteIdeasForYouProducerRecommender
import com.faire.producers.api.Dependency
import com.faire.producers.api.ProducerGraph

/**
 * Per-compiler [ViewLayoutProducerGraph] for
 * [com.faire.layout.faire_pay.FairePaySetupCompleteLayoutCompiler].
 */
@ProducerGraph
@TagProductArea(ProductArea.FAIRE_PAY)
@LayoutCompilerExecutor
@Dependency(BaseLayoutCompilerSubgraph::class)
@Dependency(FairePaySetupCompleteCompleteYourCartProducerRecommender::class)
@Dependency(FairePaySetupCompleteIdeasForYouProducerRecommender::class)
internal interface FairePaySetupCompleteViewLayoutProducerGraph : ViewLayoutProducerGraph
