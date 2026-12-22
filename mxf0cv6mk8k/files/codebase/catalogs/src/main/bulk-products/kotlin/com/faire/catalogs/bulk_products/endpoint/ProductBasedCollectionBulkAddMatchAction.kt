package com.faire.catalogs.bulk_products.endpoint

import com.faire.api.ApiException.Companion.notFound
import com.faire.api.common.toValidatedToken
import com.faire.api.requireRequest
import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.catalogs.bulk_products.BulkProductsMigratingSharedSetting.COLLECTION_BULK_ADD_PRODUCTS_FILE_MAX_BYTES
import com.faire.catalogs.bulk_products.bulk_add_products_match.service.BulkAddProductsErrorFileExporter
import com.faire.catalogs.bulk_products.bulk_add_products_match.service.BulkAddProductsMatcher
import com.faire.catalogs.bulk_products.bulk_add_products_match.service.BulkAddProductsRowReader
import com.faire.common.TokenType.PRODUCT_BASED_COLLECTION
import com.faire.common.fromJsonSafe
import com.faire.core.logging.DoNotLogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.localization.StringTranslator
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.product_based_collections.ProductBasedCollectionSettings.ENABLE_BULK_ADD_PRODUCTS_TO_COLLECTIONS_261117
import com.faire.proto.data.MatchProductBasedCollectionBulkAddRequest
import com.faire.proto.data.MatchProductBasedCollectionBulkAddResponse
import com.faire.proto.data.UserRole
import com.faire.settings.Settings
import com.faire.testing.OpenForTesting
import com.faire.webserver.Deadline
import com.faire.webserver.ExtraMediaTypes
import com.faire.webserver.HttpMediaTypes
import com.google.gson.Gson
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.PathParam
import misk.web.Post
import misk.web.RequestBody
import misk.web.RequestContentType
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes
import okhttp3.MultipartReader
import java.util.concurrent.TimeUnit

private const val PREFIX = "/api/catalogs/brand/{brand_token}/product-based-collections/bulk-add"
private const val FILE_FIELD_NAME = "file"
private const val PARAMS_FIELD_NAME = "params"
private const val MAX_PARTS = 2
private const val BYTES_PER_MB = 1024L * 1024

@Singleton
@TagProductArea(ProductArea.CORE_COLLECTIONS)
@OpenForTesting
internal class ProductBasedCollectionBulkAddMatchAction @Inject constructor(
    private val requestGuard: BrandBulkProductsRequestGuard,
    private val settings: Settings,
    private val bulkAddProductsRowReader: BulkAddProductsRowReader,
    private val bulkAddProductsMatcher: BulkAddProductsMatcher,
    private val bulkAddProductsErrorFileExporter: BulkAddProductsErrorFileExporter,
    private val gson: Gson,
    private val stringTranslator: StringTranslator,
) : WebAction {
    @Post("$PREFIX/match")
    @RequestContentType(HttpMediaTypes.MULTIPART_FORM_DATA)
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @UserSession(allowedRoles = [UserRole.MAKER, UserRole.MAKER_EDITOR, UserRole.CUSTOMER_SUPPORT, UserRole.ADMIN])
    @RequiredCapabilities([CapabilityEnum.MANAGE_CATALOG_PRODUCTS])
    @DoNotLogRequest
    @Deadline(1, TimeUnit.MINUTES)
    @EndpointPriority(Priority.LOW)
    fun matchBulkAddProducts(
        @PathParam("brand_token") requestBrandToken: String,
        @RequestBody multipartReader: MultipartReader,
    ): MatchProductBasedCollectionBulkAddResponse {
        val brandToken = requestGuard.authorizeBrand(requestBrandToken)
        if (!settings.get(brandToken, ENABLE_BULK_ADD_PRODUCTS_TO_COLLECTIONS_261117)) {
            throw notFound()
        }

        val maxFileBytes = settings.get(COLLECTION_BULK_ADD_PRODUCTS_FILE_MAX_BYTES)
        val parts = BulkProductsMultipartParts.read(
            multipartReader = multipartReader,
            fieldNames = setOf(FILE_FIELD_NAME, PARAMS_FIELD_NAME),
            maxParts = MAX_PARTS,
            maxBytesPerPart = maxFileBytes + 1,
        )
        requireRequest(parts.size <= MAX_PARTS) { "Too many parts" }
        requireRequest(parts.all { it.bytes.size <= maxFileBytes }) {
            stringTranslator.get(
                "product_based_collections.bulk_add.errors.file_too_large",
                mapOf("maximumFileSizeMb" to maxFileBytes / BYTES_PER_MB),
            )
        }
        val file = parts.lastOrNull { it.fieldName == FILE_FIELD_NAME }
        val request = parts.lastOrNull { it.fieldName == PARAMS_FIELD_NAME }
            ?.let { gson.fromJsonSafe<MatchProductBasedCollectionBulkAddRequest>(it.bytes.decodeToString()) }
        requireRequest(request != null) { "Missing parameters" }

        val rows = if (file != null) {
            requireRequest(file.contentType == ExtraMediaTypes.APPLICATION_SPREADSHEET) {
                stringTranslator.get("xlsx_bulk_uploader.error.invalid_file_type")
            }
            bulkAddProductsRowReader.readFile(brandToken, file.bytes.inputStream())
        } else {
            bulkAddProductsRowReader.readPastedIdentifiers(request.identifiers)
        }
        val match = bulkAddProductsMatcher.match(
            brandToken = brandToken,
            collectionToken = request.productBasedCollectionToken?.toValidatedToken<PRODUCT_BASED_COLLECTION>(),
            rows = rows,
        )
        if (match.failedRows.isEmpty()) {
            return match.response
        }
        return match.response.copy(
            errorFileId = bulkAddProductsErrorFileExporter.createErrorFile(brandToken, match.failedRows),
        )
    }
}
