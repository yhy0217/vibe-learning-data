package com.faire.catalogs.bulk_products.annotated_workbook.service

import com.faire.catalogs.bulk_products.file_stores.service.BrandBulkProductsFileStore
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class AnnotatedWorkbookOriginalDownloader @Inject constructor(
    private val brandBulkProductsFileStore: BrandBulkProductsFileStore,
) {
    fun download(documentId: String): ByteArray? {
        val original = brandBulkProductsFileStore.getFromS3(documentId)?.use { it.readBytes() }
        if (original != null) return original
        val expired = brandBulkProductsFileStore.getObjectSizeInS3(documentId) == null
        if (expired) return null
        error("Could not download the original upload $documentId")
    }
}
