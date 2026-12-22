package com.faire.catalogs.inventory.endpoint

import com.faire.api.ApiException.Companion.badRequest
import com.faire.api.requireRequestNotNull
import com.faire.catalogs.inventory.service.CatalogsProductInventoryCsvParser
import com.faire.catalogs.proto.GetProductInventoryCsvMappingResponse
import com.faire.core.logging.DoNotLogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.proto.data.UserRole
import com.opencsv.CSVReader
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.Post
import misk.web.RequestBody
import misk.web.RequestContentType
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes
import okhttp3.MultipartReader
import okio.Buffer
import java.io.InputStream

private const val CONTENT_DISPOSITION_HEADER = "Content-Disposition"
private const val FILE_FIELD_NAME = "file"

private val FIELD_NAME_REGEX = """name="([^"]+)""".toRegex()

/**
 * Returns inferred CSV column mappings for brand inventory uploads.
 *
 * This endpoint intentionally mirrors the retired monolith mapping semantics by accepting a multipart request
 * where the uploaded CSV is provided as the `file` form value.
 */
@Singleton
@TagProductArea(ProductArea.INVENTORY)
internal class GetProductInventoryCsvMappingAction @Inject constructor(
    private val catalogsProductInventoryCsvParser: CatalogsProductInventoryCsvParser,
) : WebAction {
    /**
     * Parses the uploaded CSV and returns inferred field mappings plus missing required columns.
     */
    @Post("/api/catalogs/product-inventory/csv-mapping")
    @RequestContentType(MediaTypes.FORM_DATA)
    @ResponseContentType("application/json")
    @UserSession(allowedRoles = [UserRole.MAKER])
    @DoNotLogRequest
    fun getProductInventoryCsvMapping(
        @RequestBody multipartReader: MultipartReader,
    ): GetProductInventoryCsvMappingResponse {
        val uploadedFile = extractFileContentInputStream(multipartReader)
        return catalogsProductInventoryCsvParser.extractMappings(
            csvReader = CSVReader(uploadedFile.bufferedReader()),
        )
    }

    private fun extractFileContentInputStream(multipartReader: MultipartReader): InputStream {
        multipartReader.use { reader ->
            while (true) {
                val part = reader.nextPart() ?: break
                part.use usePart@{ multipartPart ->
                    val contentDisposition = multipartPart.headers[CONTENT_DISPOSITION_HEADER] ?: return@usePart
                    val fieldName = requireRequestNotNull(contentDisposition.extractFieldName()) { "file" }
                    if (fieldName != FILE_FIELD_NAME) {
                        return@usePart
                    }
                    val buffer = Buffer()
                    multipartPart.body.readAll(buffer)
                    return buffer.readByteArray().inputStream()
                }
            }
        }
        throw badRequest("Missing file field in multipart request")
    }

    private fun String.extractFieldName(): String? {
        return FIELD_NAME_REGEX.find(this)?.groupValues?.get(1)
    }
}
