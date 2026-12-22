package com.faire.catalogs.bulk_products.file_stores

import com.faire.catalogs.bulk_products.file_stores.service.BrandExportedCatalogFileStore
import com.faire.common.test.ResettableFake
import com.faire.core.time.Clock
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.io.InputStream

@Singleton
internal class FakeBrandExportedCatalogFileStore @Inject constructor(
    clock: Clock,
) : BrandExportedCatalogFileStore(clock), ResettableFake {
    private var shouldFailNextUpload = false

    fun failNextUpload() {
        shouldFailNextUpload = true
    }

    override fun reset() {
        shouldFailNextUpload = false
    }

    override fun saveToS3(documentId: String, inputStream: InputStream) {
        if (shouldFailNextUpload) {
            shouldFailNextUpload = false
            throw Exception("Could not upload $documentId")
        }

        super.saveToS3(documentId, inputStream)
    }
}
