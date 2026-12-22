package com.faire.layout_compiler.producers

import com.faire.layout_compiler.RecommenderData
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.producers.api.RunOnRequestThread
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Trivial producer so every `ViewLayoutProducerGraph` still compiles once [RecommenderDataProducer]'s
 * `@Collector` input requires at least one `ComponentProducerRecommender` node wired into the graph.
 */
@RunOnRequestThread
@Singleton
class NoopRecommenderDataProducer @Inject constructor() : Producer {
    @Produces
    fun produces(): RecommenderData? = null
}
