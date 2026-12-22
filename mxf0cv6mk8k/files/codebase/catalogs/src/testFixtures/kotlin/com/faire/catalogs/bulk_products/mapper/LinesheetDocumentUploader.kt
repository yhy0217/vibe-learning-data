package com.faire.catalogs.bulk_products.mapper

import com.faire.common.Token
import com.faire.common.TokenType.DOCUMENT
import com.faire.core.vendor.amazon.s3.S3Client
import com.faire.documents.FakeInternalDocumentServiceApi
import jakarta.inject.Inject
import java.io.InputStream

class LinesheetDocumentUploader @Inject internal constructor(
    private val s3Client: S3Client,
    private val internalDocumentServiceApi: FakeInternalDocumentServiceApi,
) {
    fun upload(fileName: String, content: InputStream): Token<DOCUMENT> {
        s3Client.putDocument(fileName, content)
        return internalDocumentServiceApi.addDocument(fileName)
    }
}
