package com.faire.catalogs.inventory.endpoint

import com.faire.api.ApiException.Companion.badRequest
import com.faire.api.ApiException.Companion.unauthorized
import com.faire.api.requireRequest
import com.faire.catalogs.inventory.service.CatalogsProductInventoryCsvParser
import com.faire.catalogs.proto.GetProductInventoryCsvMappingResponse.FieldName.BRAND_CODE
import com.faire.catalogs.proto.GetProductInventoryCsvMappingResponse.FieldName.ON_HAND_UNITS
import com.faire.catalogs.proto.UploadProductInventoryCsvParseRequest
import com.faire.catalogs.proto.UploadProductInventoryCsvParseResponse
import com.faire.common.fromJsonSafe
import com.faire.core.logging.DoNotLogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.retrofit.safeExecuteOrThrow
import com.faire.core.session.SessionDataProvider
import com.faire.core.session.UserSession
import com.faire.proto.data.UserMilestone
import com.faire.proto.data.UserRole
import com.faire.users.InternalMilestoneServiceApi
import com.faire.users.internal_service.SetBrandMilestoneRequest
import com.faire.webserver.Deadline
import com.google.gson.Gson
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
import java.util.concurrent.TimeUnit

private const val CONTENT_DISPOSITION_HEADER = "Content-Disposition"
private const val FILE_FIELD_NAME = "file"
private const val PARAMS_FIELD_NAME = "params"

private val FIELD_NAME_REGEX = """name="([^"]+)""".toRegex()

/**
 * Parses the uploaded inventory CSV using the provided field mappings and returns matched rows and errors.
 *
 * This endpoint intentionally mirrors the retired monolith upload semantics formerly served at
 * POST /api/product-inventory/upload-csv,
 * accepting a multipart request with a `file` form field (CSV) and a `params` form field (JSON-encoded
 * UploadProductInventoryCsvParseRequest).
 */
@Singleton
@TagProductArea(ProductArea.INVENTORY)
internal class UploadProductInventoryCsvAction @Inject constructor(
    private val catalogsProductInventoryCsvParser: CatalogsProductInventoryCsvParser,
    private val internalMilestoneServiceApi: InternalMilestoneServiceApi,
    private val sessionDataProvider: SessionDataProvider,
    private val gson: Gson,
) : WebAction {
    @Post("/api/catalogs/product-inventory/upload-csv")
    @RequestContentType(MediaTypes.FORM_DATA)
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @UserSession(allowedRoles = [UserRole.MAKER])
    @Deadline(3, TimeUnit.MINUTES)
    @DoNotLogRequest
    fun uploadProductInventoryCsv(
        @RequestBody multipartReader: MultipartReader,
    ): UploadProductInventoryCsvParseResponse {
        val brandToken = sessionDataProvider.getOrThrow().brandToken ?: throw unauthorized()

        val (uploadedFile, paramsJson) = extractMultipartFields(multipartReader)

        requireRequest(uploadedFile != null) { "Please upload a csv file." }
        val request = paramsJson?.let { gson.fromJsonSafe<UploadProductInventoryCsvParseRequest>(it) }
        requireRequest(request != null) { "Missing parameters" }

        val hasAllMappedFieldNames = request.fieldMappings.all { it.mappedFieldName != null }
        requireRequest(hasAllMappedFieldNames) { "Field mappings is missing a mapped field name" }

        val hasAllColumnIndices = request.fieldMappings.all { it.columnIndex != null }
        requireRequest(hasAllColumnIndices) { "Field mappings is missing a column index" }

        val fieldNameToIndex = request.fieldMappings.associate { it.mappedFieldName!! to it.columnIndex!! }
        val brandCodeIndex = fieldNameToIndex[BRAND_CODE]
            ?: throw badRequest("Missing index mapping for BRAND_CODE")
        val inventoryUnitsIndex = fieldNameToIndex[ON_HAND_UNITS]
            ?: throw badRequest("Missing index mapping for ON_HAND_UNITS")

        val extractedRowsResponse = catalogsProductInventoryCsvParser.extractRows(
            inputStream = uploadedFile,
            brandToken = brandToken,
            brandCodeIndex = brandCodeIndex,
            inventoryUnitsIndex = inventoryUnitsIndex,
        )

        internalMilestoneServiceApi.setBrandMilestones(
            SetBrandMilestoneRequest(
                brandMilestones = listOf(
                    SetBrandMilestoneRequest.BrandMilestonePair(
                        brandToken = brandToken.id,
                        brandMilestone = UserMilestone.BrandMilestone.INVENTORY_CSV_UPLOAD,
                    ),
                ),
            ),
        ).safeExecuteOrThrow {
            RuntimeException("Failed to record INVENTORY_CSV_UPLOAD milestone for brand $brandToken")
        }

        return UploadProductInventoryCsvParseResponse(
            matchedRows = extractedRowsResponse.matchedRows,
            rowErrors = extractedRowsResponse.rowErrors,
        )
    }

    private data class MultipartFields(val file: InputStream?, val params: String?)

    private fun extractMultipartFields(multipartReader: MultipartReader): MultipartFields {
        var file: InputStream? = null
        var params: String? = null

        multipartReader.use { reader ->
            while (true) {
                val part = reader.nextPart() ?: break
                part.use usePart@{ multipartPart ->
                    val contentDisposition = multipartPart.headers[CONTENT_DISPOSITION_HEADER] ?: return@usePart
                    val fieldName = FIELD_NAME_REGEX.find(contentDisposition)?.groupValues?.get(1)
                        ?: return@usePart
                    val buffer = Buffer()
                    multipartPart.body.readAll(buffer)
                    when (fieldName) {
                        FILE_FIELD_NAME -> file = buffer.readByteArray().inputStream()
                        PARAMS_FIELD_NAME -> params = buffer.readUtf8()
                    }
                }
            }
        }

        return MultipartFields(file = file, params = params)
    }
}
