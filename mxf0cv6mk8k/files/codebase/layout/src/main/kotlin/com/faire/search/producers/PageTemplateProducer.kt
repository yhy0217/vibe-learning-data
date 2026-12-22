package com.faire.search.producers

import com.faire.core.session.RequestInformation
import com.faire.layout.page_template.PageTemplateSelector
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class PageTemplateProducer @Inject constructor(
    private val pageTemplateSelector: PageTemplateSelector,
) : Producer {
    @Produces
    fun produces(
        pageNumber: Long,
        requestInformation: RequestInformation?,
    ): PageTemplateSelector.PageTemplateData {
        return pageTemplateSelector.getTemplate(
            pageNumber = pageNumber.toInt(),
            requestInformation = requestInformation,
        )
    }
}
