package com.faire.seo.producers

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.events.DataFetchIdentifiers
import com.faire.producers.api.Dependency
import com.faire.producers.api.Producer
import com.faire.producers.api.ProducerGraph
import com.faire.producers.api.ProducerGraphExecutorQualifier
import com.faire.producers.api.Produces
import com.faire.proto.data.DiscoverPageFilteredSectionsResponse.FilteredProductGrid
import jakarta.inject.Qualifier

@ProducerGraph
@TagProductArea(ProductArea.LOGGED_OUT_RETAILERS)
@FilteredProductGridsExecutor
@Dependency(FilterSectionsTitleProducerGraph::class, FilterSectionTitle::class)
@Dependency(FilteredProductGridsProducer::class)
@Dependency(LeanProductTileProducer::class)
@Dependency(ProductGridCtaLinkProducer::class, ProductGridCtaLink::class)
internal interface FilteredProductGridsProducerGraph : Producer {
    @Produces
    fun produce(
        query: String,
        relatedFilterKeys: List<String>,
        dataFetchIdentifiers: DataFetchIdentifiers,
    ): List<FilteredProductGrid>
}

@Qualifier
@ProducerGraphExecutorQualifier
@Retention(AnnotationRetention.RUNTIME)
annotation class FilteredProductGridsExecutor
