package com.faire.layout_compiler.producers

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.homepage.critical_restocks.CriticalRestocksFeedExclusionsProducer
import com.faire.homepage.critical_restocks.CriticalRestocksFeedSelectionProducerGraph
import com.faire.layout.home_feed.HomeFeedGridProducerRecommender
import com.faire.layout.home_feed.HomeFeedProductsSearchProducer
import com.faire.layout.home_feed.HomeFeedStoresLikeYoursProducerRecommender
import com.faire.layout.home_feed.HomeFeedTitleProducerRecommender
import com.faire.producers.api.Dependency
import com.faire.producers.api.ProducerGraph

/**
 * Per-compiler [ViewLayoutProducerGraph] for [com.faire.layout.home_feed.HomeFeedLayoutCompiler].
 */
@ProducerGraph
@TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)
@LayoutCompilerExecutor
@Dependency(BaseLayoutCompilerSubgraph::class)
@Dependency(CriticalRestocksFeedExclusionsProducer::class)
@Dependency(CriticalRestocksFeedSelectionProducerGraph::class)
@Dependency(HomeFeedProductsSearchProducer::class)
@Dependency(HomeFeedTitleProducerRecommender::class)
@Dependency(HomeFeedGridProducerRecommender::class)
@Dependency(HomeFeedStoresLikeYoursProducerRecommender::class)
internal interface HomeFeedViewLayoutProducerGraph : ViewLayoutProducerGraph
