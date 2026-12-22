package com.faire.layout.brand_page.producers

import com.faire.common.UrlFactory
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class BrandPageFeedUrlFactoryProducer @Inject constructor(
    private val urlFactoryBuilderProvider: UrlFactory.Builder.Provider,
) : Producer {
    @Produces
    fun produces(): UrlFactory = urlFactoryBuilderProvider.get().build(viewOnTheWeb = true)
}
