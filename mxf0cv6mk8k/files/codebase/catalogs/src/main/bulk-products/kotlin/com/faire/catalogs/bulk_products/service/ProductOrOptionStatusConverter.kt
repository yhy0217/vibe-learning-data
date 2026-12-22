package com.faire.catalogs.bulk_products.service

import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class ProductOrOptionStatusConverter @Inject constructor(
    private val productOrOptionStatusTranslationProvider: ProductOrOptionStatusTranslationProvider,
) {

    fun toLifecycleStateString(status: ProductOrOptionStatus): String {
        val localizedStatuses = productOrOptionStatusTranslationProvider.get()

        return when (status) {
            ProductOrOptionStatus.UNPUBLISHED, ProductOrOptionStatus.INACTIVE -> localizedStatuses.unpublishedStatusString
            ProductOrOptionStatus.DELETED -> localizedStatuses.deletedStatusString
            ProductOrOptionStatus.DRAFT -> localizedStatuses.draftStatusString
            ProductOrOptionStatus.ACTIVE,
            ProductOrOptionStatus.BACKORDERED,
            ProductOrOptionStatus.OUT_OF_STOCK,
            ProductOrOptionStatus.PUBLISHED,
            -> localizedStatuses.publishedStatusString
        }
    }

    fun fromLifecycleStateString(localizedStatus: String?): ProductOrOptionStatus? {
        if (localizedStatus.isNullOrBlank()) return ProductOrOptionStatus.PUBLISHED // default to published

        val localizedStatuses = productOrOptionStatusTranslationProvider.get()

        return when (localizedStatus) {
            localizedStatuses.activeStatusString -> ProductOrOptionStatus.ACTIVE
            localizedStatuses.backorderedStatusString -> ProductOrOptionStatus.BACKORDERED
            localizedStatuses.deletedStatusString -> ProductOrOptionStatus.DELETED
            localizedStatuses.draftStatusString -> ProductOrOptionStatus.DRAFT
            localizedStatuses.inactiveStatusString -> ProductOrOptionStatus.INACTIVE
            localizedStatuses.outOfStockStatusString -> ProductOrOptionStatus.OUT_OF_STOCK
            localizedStatuses.publishedStatusString -> ProductOrOptionStatus.PUBLISHED
            localizedStatuses.unpublishedStatusString -> ProductOrOptionStatus.UNPUBLISHED
            else -> null
        }
    }
}
