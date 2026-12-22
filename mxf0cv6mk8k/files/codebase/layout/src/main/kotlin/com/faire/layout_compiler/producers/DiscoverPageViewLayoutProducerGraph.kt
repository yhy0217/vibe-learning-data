package com.faire.layout_compiler.producers

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.discover_page.DiscoverPageHeroSduiRecommender
import com.faire.producers.api.Dependency
import com.faire.producers.api.ProducerGraph

@ProducerGraph
@TagProductArea(ProductArea.SEO)
@LayoutCompilerExecutor
@Dependency(BaseLayoutCompilerSubgraph::class)
@Dependency(DiscoverPageHeroSduiRecommender::class)
internal interface DiscoverPageViewLayoutProducerGraph : ViewLayoutProducerGraph
