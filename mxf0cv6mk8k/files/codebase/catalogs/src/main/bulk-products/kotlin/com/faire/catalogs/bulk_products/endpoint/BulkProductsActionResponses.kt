package com.faire.catalogs.bulk_products.endpoint

import com.faire.catalogs.bulk_products.service.BrandBulkProductService.XlsxStreamWriter
import com.faire.common.Token
import com.faire.common.TokenType.BATCH_OPERATION
import com.faire.proto.data.BulkProductExportResponse
import com.google.gson.Gson
import misk.web.Response
import misk.web.ResponseBody
import misk.web.mediatype.MediaTypes
import misk.web.toResponseBody
import okhttp3.Headers
import okio.Buffer
import okio.ByteString.Companion.toByteString

private const val HTTP_ACCEPTED = 202

internal object BulkProductsActionResponses {
    fun xlsxDownload(fileName: String, xlsxStreamWriter: XlsxStreamWriter): Response<ResponseBody> {
        val buffer = Buffer()
        xlsxStreamWriter.write(buffer.outputStream())
        return fileDownload(fileName, buffer.readByteArray())
    }

    fun fileDownload(fileName: String, bytes: ByteArray): Response<ResponseBody> {
        return Response(
            body = bytes.toByteString().toResponseBody(),
            headers = Headers.headersOf("Content-Disposition", "attachment; filename=\"$fileName\""),
        )
    }

    fun acceptedExport(gson: Gson, batchOperationToken: Token<BATCH_OPERATION>): Response<ResponseBody> {
        return Response(
            body = gson.toJson(BulkProductExportResponse(batchOperationToken = batchOperationToken.id)).toResponseBody(),
            headers = Headers.headersOf("Content-Type", MediaTypes.APPLICATION_JSON),
            statusCode = HTTP_ACCEPTED,
        )
    }
}
