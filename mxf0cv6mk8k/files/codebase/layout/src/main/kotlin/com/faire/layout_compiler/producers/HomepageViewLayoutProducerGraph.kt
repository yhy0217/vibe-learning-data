package com.faire.layout_compiler.producers

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.homepage.critical_restocks.CriticalRestocksSelectionProducerGraph
import com.faire.layout.homepage.CriticalRestocksSduiRecommender
import com.faire.layout.homepage.HomepageBannerProducerRecommender
import com.faire.layout.homepage.market_specials_based_recommenders.MarketHeroBannerPayloadProducer
import com.faire.layout.homepage.mobile_specific_recommenders.HomepageCategoryPillsProducerRecommender
import com.faire.layout.recommendations.sdui.ThematicIdeasSduiProducerRecommender
import com.faire.producers.api.Dependency
import com.faire.producers.api.ProducerGraph

/**
 * Per-compiler [ViewLayoutProducerGraph] for [com.faire.layout.homepage.HomepageLayoutCompiler].
 */
@ProducerGraph
@TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)
@LayoutCompilerExecutor
@Dependency(BaseLayoutCompilerSubgraph::class)
@Dependency(CriticalRestocksSduiRecommender::class)
@Dependency(CriticalRestocksSelectionProducerGraph::class)
@Dependency(HomepageBannerProducerRecommender::class)
@Dependency(HomepageCategoryPillsProducerRecommender::class)
@Dependency(MarketHeroBannerPayloadProducer::class)
@Dependency(ThematicIdeasSduiProducerRecommender::class)
internal interface HomepageViewLayoutProducerGraph : ViewLayoutProducerGraph
