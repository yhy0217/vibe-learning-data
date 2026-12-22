package com.faire.catalogs.test.inventory

import com.faire.catalogs.inventory.endpoint.GetProductInventoryCsvMappingAction
import com.faire.catalogs.proto.GetProductInventoryCsvMappingResponse
import com.faire.catalogs.test.brands.BrandUserTester
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.MultipartReader
import okhttp3.RequestBody.Companion.toRequestBody
import okio.Buffer
import java.io.InputStream

fun BrandUserTester.getProductInventoryCsvMapping(
    uploadedInputStream: InputStream,
): GetProductInventoryCsvMappingResponse {
    val multipartReader = createMultipartReader(uploadedInputStream)
    return action<GetProductInventoryCsvMappingAction>().getProductInventoryCsvMapping(multipartReader)
}

private fun createMultipartReader(uploadedInputStream: InputStream): MultipartReader {
    val multipartBody = MultipartBody.Builder()
        .setType(MultipartBody.FORM)
        .addFormDataPart(
            "file",
            "inventory.csv",
            uploadedInputStream.readBytes().toRequestBody("text/csv".toMediaType()),
        )
        .build()

    val buffer = Buffer()
    multipartBody.writeTo(buffer)
    return MultipartReader(buffer, multipartBody.boundary)
}
