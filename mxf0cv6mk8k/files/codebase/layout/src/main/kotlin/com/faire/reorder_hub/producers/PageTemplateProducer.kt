package com.faire.reorder_hub.producers

import com.faire.category.CategoryPathIdentifiers
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.session.RequestInformation
import com.faire.layout.page_template.PageTemplateSelector
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.RequestPaginationData
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class PageTemplateProducer @Inject constructor(
    private val pageTemplateSelector: PageTemplateSelector,
    private val requestInformationProvider: ActionScopedOptional<RequestInformation>,
) : Producer {
    @Produces
    fun produce(paginationData: RequestPaginationData): PageTemplateSelector.PageTemplateData {
        val pageNumber = requireNotNull(paginationData.pageNumber) { "Fetching reorder hub without page number" }
        return pageTemplateSelector.getTemplate(
            pageNumber = pageNumber.toInt(),
            categoryPathIdentifier = CategoryPathIdentifiers.REORDER_HUB,
            requestInformation = requestInformationProvider.getIfInScope(),
        )
    }
}
