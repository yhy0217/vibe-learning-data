package com.faire.catalogs.products.events

import com.faire.catalogs.products.UpdateBrandProductsCurrencyJob
import com.faire.core.event.BatchEventConsumer
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.money.BrandProductsCurrencyChangeEvent
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.BRAND_ONBOARDING)
internal class CatalogsBrandProductsCurrencyChangeEventConsumer @Inject constructor(
    private val jobPublisher: JobPublisher,
) : BatchEventConsumer<BrandProductsCurrencyChangeEvent> {
    override fun consumeBatch(events: List<BrandProductsCurrencyChangeEvent>) {
        jobPublisher.publishInBatch(
            events.map { event ->
                UpdateBrandProductsCurrencyJob(
                    brandToken = event.brandToken,
                    targetCurrency = event.targetCurrency,
                    sourceCurrency = event.sourceCurrency,
                )
            },
        )
    }
}
