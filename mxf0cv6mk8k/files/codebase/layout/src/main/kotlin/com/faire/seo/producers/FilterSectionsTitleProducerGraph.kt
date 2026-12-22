package com.faire.seo.producers

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.producers.api.Dependency
import com.faire.producers.api.Producer
import com.faire.producers.api.ProducerGraph
import com.faire.producers.api.ProducerGraphExecutorQualifier
import com.faire.producers.api.Produces
import jakarta.inject.Qualifier

@ProducerGraph
@TagProductArea(ProductArea.SEO)
@FilterSectionsTitleExecutor
@Dependency(CategoryOrTaxonomyDataProvider::class)
@Dependency(FilterSectionsTitleProducer::class)
interface FilterSectionsTitleProducerGraph : Producer {
    @Produces
    fun produce(relatedFilterKeys: List<String>): Map<String, String?>
}

/**
 * Qualifier for the executor that produces the titles for the product grid carousels.
 */
@Qualifier
@ProducerGraphExecutorQualifier
@Retention(AnnotationRetention.RUNTIME)
annotation class FilterSectionsTitleExecutor
