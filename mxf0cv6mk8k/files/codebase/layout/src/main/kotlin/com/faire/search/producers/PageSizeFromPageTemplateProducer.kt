package com.faire.search.producers

import com.faire.layout.page_template.PageTemplateSelector
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class PageSizeFromPageTemplateProducer @Inject constructor() : Producer {
    @Produces
    fun produces(
        pageTemplate: PageTemplateSelector.PageTemplateData,
    ): Long {
        return pageTemplate.template.pageSize.toLong()
    }
}
