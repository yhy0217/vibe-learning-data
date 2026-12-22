package com.faire.catalogs.test.inventory

import com.faire.catalogs.inventory.endpoint.UploadProductInventoryCsvAction
import com.faire.catalogs.proto.GetProductInventoryCsvMappingResponse.FieldMapping
import com.faire.catalogs.proto.UploadProductInventoryCsvParseRequest
import com.faire.catalogs.proto.UploadProductInventoryCsvParseResponse
import com.faire.catalogs.test.brands.BrandUserTester
import com.google.gson.Gson
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.MultipartReader
import okhttp3.RequestBody.Companion.toRequestBody
import okio.Buffer
import java.io.InputStream

private val gson = Gson()

fun BrandUserTester.uploadProductInventoryCsv(
    uploadedInputStream: InputStream,
    fieldMappings: List<FieldMapping>,
): UploadProductInventoryCsvParseResponse {
    val multipartReader = createUploadMultipartReader(uploadedInputStream, fieldMappings)
    return action<UploadProductInventoryCsvAction>().uploadProductInventoryCsv(multipartReader)
}

private fun createUploadMultipartReader(
    uploadedInputStream: InputStream,
    fieldMappings: List<FieldMapping>,
): MultipartReader {
    val paramsJson = gson.toJson(UploadProductInventoryCsvParseRequest(fieldMappings = fieldMappings))
    val multipartBody = MultipartBody.Builder()
        .setType(MultipartBody.FORM)
        .addFormDataPart(
            "file",
            "inventory.csv",
            uploadedInputStream.readBytes().toRequestBody("text/csv".toMediaType()),
        )
        .addFormDataPart("params", paramsJson)
        .build()

    val buffer = Buffer()
    multipartBody.writeTo(buffer)
    return MultipartReader(buffer, multipartBody.boundary)
}
