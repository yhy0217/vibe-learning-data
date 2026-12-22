package com.faire.seo.producers

import com.faire.core.protos.getUniqueDisplayName
import com.faire.producers.api.Batched
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import jakarta.inject.Inject
import jakarta.inject.Qualifier
import jakarta.inject.Singleton

@Qualifier
@Retention(AnnotationRetention.RUNTIME)
@Target(AnnotationTarget.VALUE_PARAMETER)
internal annotation class FilterSectionTitle

@Singleton
internal open class FilterSectionsTitleProducer @Inject constructor() : Producer {
    @Produces
    open fun produces(
        @Batched(1) filterKeyToCategoryOrTaxonomyDataMap: Map<String, CategoryOrTaxonomyData?>,
    ): Map<String, String?> {
        return filterKeyToCategoryOrTaxonomyDataMap.mapValues { getTitle(it.value) }
    }

    internal fun getTitle(categoryOrTaxonomyData: CategoryOrTaxonomyData?): String? {
        return when (categoryOrTaxonomyData?.type) {
            CategoryOrTaxonomyType.CATEGORY -> {
                categoryOrTaxonomyData.category?.getUniqueDisplayName()
            }
            CategoryOrTaxonomyType.TAXONOMY -> {
                categoryOrTaxonomyData.title
            }
            null -> null
        }
    }
}
