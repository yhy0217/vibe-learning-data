package com.faire.catalogs.bulk_products.endpoint

import com.faire.api.ApiException.Companion.badRequest
import com.faire.api.ApiException.Companion.notFound
import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.catalogs.bulk_products.bulk_add_products_match.service.BulkAddProductsErrorFileExporter
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.product_based_collections.ProductBasedCollectionSettings.ENABLE_BULK_ADD_PRODUCTS_TO_COLLECTIONS_261117
import com.faire.proto.data.UserRole
import com.faire.settings.Settings
import com.faire.testing.OpenForTesting
import com.faire.webserver.ExtraMediaTypes
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.Get
import misk.web.PathParam
import misk.web.Response
import misk.web.ResponseBody
import misk.web.ResponseContentType
import misk.web.actions.WebAction

private const val PREFIX = "/api/catalogs/brand/{brand_token}/product-based-collections/bulk-add"
private const val ERROR_FILE_NAME = "faire-products-with-errors.xlsx"
private const val INVALID_ERROR_FILE_ID_MESSAGE = "Invalid error file id"

private val ERROR_FILE_ID_REGEX = Regex("^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$")

@Singleton
@TagProductArea(ProductArea.CORE_COLLECTIONS)
@OpenForTesting
internal class ProductBasedCollectionBulkAddErrorsAction @Inject constructor(
    private val requestGuard: BrandBulkProductsRequestGuard,
    private val settings: Settings,
    private val bulkAddProductsErrorFileExporter: BulkAddProductsErrorFileExporter,
) : WebAction {
    @Get("$PREFIX/errors/{error_file_id}")
    @ResponseContentType(ExtraMediaTypes.APPLICATION_SPREADSHEET)
    @UserSession(allowedRoles = [UserRole.MAKER, UserRole.MAKER_EDITOR, UserRole.CUSTOMER_SUPPORT, UserRole.ADMIN])
    @RequiredCapabilities([CapabilityEnum.MANAGE_CATALOG_PRODUCTS])
    @EndpointPriority(Priority.LOW)
    fun downloadBulkAddErrorFile(
        @PathParam("brand_token") requestBrandToken: String,
        @PathParam("error_file_id") errorFileId: String,
    ): Response<ResponseBody> {
        val brandToken = requestGuard.authorizeBrand(requestBrandToken)
        requestGuard.acquireDocumentAccess(brandToken)
        if (!settings.get(brandToken, ENABLE_BULK_ADD_PRODUCTS_TO_COLLECTIONS_261117)) {
            throw notFound()
        }
        if (!ERROR_FILE_ID_REGEX.matches(errorFileId)) throw badRequest(INVALID_ERROR_FILE_ID_MESSAGE)

        val bytes = bulkAddProductsErrorFileExporter.getErrorFile(brandToken, errorFileId) ?: throw notFound()
        return BulkProductsActionResponses.fileDownload(fileName = ERROR_FILE_NAME, bytes = bytes)
    }
}
