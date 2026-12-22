package com.faire.layout_compiler.producers

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.recommendations.sdui.RelatedThematicIdeasSduiProducerRecommender
import com.faire.layout.recommendations.sdui.ThematicIdeaProductGridHeaderSduiProducerRecommender
import com.faire.layout.recommendations.sdui.ThematicIdeaProductGridSduiProducerRecommender
import com.faire.producers.api.Dependency
import com.faire.producers.api.ProducerGraph

/**
 * Per-compiler [ViewLayoutProducerGraph] for
 * [com.faire.layout.thematic_idea_page.ThematicIdeaPageLayoutCompiler].
 */
@ProducerGraph
@TagProductArea(ProductArea.RECOMMENDATIONS_INFRASTRUCTURE)
@LayoutCompilerExecutor
@Dependency(BaseLayoutCompilerSubgraph::class)
@Dependency(ThematicIdeaProductGridHeaderSduiProducerRecommender::class)
@Dependency(ThematicIdeaProductGridSduiProducerRecommender::class)
@Dependency(RelatedThematicIdeasSduiProducerRecommender::class)
internal interface ThematicIdeaPageViewLayoutProducerGraph : ViewLayoutProducerGraph
