package com.faire.catalogs.bulk_products.endpoint

import com.faire.api.ApiException.Companion.notFound
import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.catalogs.bulk_products.collection_bulk_add_products.service.CollectionBulkAddProductsWriter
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
private const val TEMPLATE_FILE_NAME = "faire-products-template.xlsx"

@Singleton
@TagProductArea(ProductArea.CORE_COLLECTIONS)
@OpenForTesting
internal class ProductBasedCollectionBulkAddTemplateAction @Inject constructor(
    private val requestGuard: BrandBulkProductsRequestGuard,
    private val settings: Settings,
    private val collectionBulkAddProductsWriter: CollectionBulkAddProductsWriter,
) : WebAction {
    @Get("$PREFIX/template.xlsx")
    @ResponseContentType(ExtraMediaTypes.APPLICATION_SPREADSHEET)
    @UserSession(allowedRoles = [UserRole.MAKER, UserRole.MAKER_EDITOR, UserRole.CUSTOMER_SUPPORT, UserRole.ADMIN])
    @RequiredCapabilities([CapabilityEnum.READ_CATALOG_PRODUCTS])
    @EndpointPriority(Priority.LOW)
    fun downloadBulkAddTemplate(
        @PathParam("brand_token") requestBrandToken: String,
    ): Response<ResponseBody> {
        val brandToken = requestGuard.authorizeBrand(requestBrandToken)
        if (!settings.get(brandToken, ENABLE_BULK_ADD_PRODUCTS_TO_COLLECTIONS_261117)) {
            throw notFound()
        }

        return BulkProductsActionResponses.fileDownload(
            fileName = TEMPLATE_FILE_NAME,
            bytes = collectionBulkAddProductsWriter.writeTemplate(brandToken),
        )
    }
}
