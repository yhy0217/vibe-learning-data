package com.faire.layout.brand_page.producers

import com.faire.layout.brand_page.BrandPageGridPageTemplates
import com.faire.layout.brand_page.producers.qualifiers.RequestedPageSize
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class BrandPageGridPageSizeProducer @Inject constructor() : Producer {
    @Produces
    fun produces(
        pageTemplates: BrandPageGridPageTemplates,
        @RequestedPageSize requestedPageSize: Long?,
    ): Long = BrandPageGridPageSizeResolver.resolve(
        requestedPageSize = requestedPageSize,
        maxPageSize = pageTemplates.pageSize.toLong(),
    )
}
