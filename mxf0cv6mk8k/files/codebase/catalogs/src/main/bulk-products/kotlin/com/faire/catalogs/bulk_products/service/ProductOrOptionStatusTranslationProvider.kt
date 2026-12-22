package com.faire.catalogs.bulk_products.service

import com.faire.catalogs.bulk_products.service.ProductOrOptionStatuses
import com.faire.localization.StringTranslator
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class ProductOrOptionStatusTranslationProvider @Inject constructor(
    private val stringTranslator: StringTranslator,
) {
    fun get(): ProductOrOptionStatuses {
        val publishedStatusString = stringTranslator.get("xlsx_bulk_uploader.product_or_option_status.published")
        val unpublishedStatusString = stringTranslator.get("xlsx_bulk_uploader.product_or_option_status.unpublished")
        val deletedStatusString = stringTranslator.get("xlsx_bulk_uploader.product_or_option_status.deleted")
        val draftStatusString = stringTranslator.get("xlsx_bulk_uploader.product_or_option_status.draft_v2")
        val activeStatusString = stringTranslator.get("xlsx_bulk_uploader.product_or_option_status.active")
        val inactiveStatusString = stringTranslator.get("xlsx_bulk_uploader.product_or_option_status.inactive")
        val backorderedStatusString = stringTranslator.get("xlsx_bulk_uploader.product_or_option_status.backordered")
        val outOfStockStatusString = stringTranslator.get("xlsx_bulk_uploader.product_or_option_status.out_of_stock")

        return ProductOrOptionStatuses(
            publishedStatusString = publishedStatusString,
            unpublishedStatusString = unpublishedStatusString,
            deletedStatusString = deletedStatusString,
            draftStatusString = draftStatusString,
            activeStatusString = activeStatusString,
            inactiveStatusString = inactiveStatusString,
            backorderedStatusString = backorderedStatusString,
            outOfStockStatusString = outOfStockStatusString,
        )
    }
}
