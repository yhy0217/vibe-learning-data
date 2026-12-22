package com.faire.search.producers

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.events.DataFetchIdentifiers
import com.faire.producers.api.Dependency
import com.faire.producers.api.Producer
import com.faire.producers.api.ProducerGraph
import com.faire.producers.api.ProducerGraphExecutorQualifier
import com.faire.producers.api.Produces
import com.faire.proto.logging.ProductContainerDefinition
import jakarta.inject.Qualifier

@ProducerGraph
@TagProductArea(ProductArea.SEARCH_SUGGESTIONS)
@MissionExecutionExecutor
@Dependency(MissionSearchResultsProducer::class)
internal interface MissionExecutionProducerGraph : Producer {
    @Produces
    fun produce(
        missionSearchQueries: List<MissionSearchQuery>,
        filterKeys: List<String>,
        dataFetchIdentifiers: DataFetchIdentifiers,
        productContainerDefinition: ProductContainerDefinition? = null,
    ): List<MissionSearchResult>
}

@Qualifier
@ProducerGraphExecutorQualifier
@Retention(AnnotationRetention.RUNTIME)
@Target(AnnotationTarget.FUNCTION, AnnotationTarget.CLASS, AnnotationTarget.VALUE_PARAMETER)
internal annotation class MissionExecutionExecutor
