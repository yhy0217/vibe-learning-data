package com.faire.catalogs.bulk_products.endpoint

import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.catalogs.bulk_products.service.BrandBulkProductService
import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.proto.data.UserRole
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

private const val TEMPLATE_FILE_NAME = "faire-products-template.xlsx"

@Singleton
@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
@OpenForTesting
internal class BrandBulkProductTemplatesAction @Inject constructor(
    private val brandBulkProductService: BrandBulkProductService,
    private val requestGuard: BrandBulkProductsRequestGuard,
) : WebAction {
    @Get("${BrandBulkProductsPaths.PREFIX}/apparel-import-template")
    @ResponseContentType(ExtraMediaTypes.APPLICATION_SPREADSHEET)
    @UserSession(allowedRoles = [UserRole.ADMIN, UserRole.MAKER, UserRole.MAKER_EDITOR, UserRole.CUSTOMER_SUPPORT])
    @RequiredCapabilities([CapabilityEnum.VIEW_BULK_PRODUCT_IMPORT_RUNS])
    @EndpointPriority(Priority.LOW)
    fun importTemplate(
        @PathParam("brand_token") requestBrandToken: String,
    ): Response<ResponseBody> {
        val brandToken = requestGuard.authorizeBrand(requestBrandToken)
        return BulkProductsActionResponses.xlsxDownload(
            TEMPLATE_FILE_NAME,
            brandBulkProductService.createBulkImportTemplate(brandToken),
        )
    }

    @Get("${BrandBulkProductsPaths.PREFIX}/import-template/validation-only")
    @ResponseContentType(ExtraMediaTypes.APPLICATION_SPREADSHEET)
    @UserSession(allowedRoles = [UserRole.ALL])
    @EndpointPriority(Priority.LOW)
    @TagProductArea(ProductArea.XLSX_ONBOARDING_IMPORT)
    fun getValidationOnlyTemplate(
        @PathParam("brand_token") requestBrandToken: String,
    ): Response<ResponseBody> {
        return BulkProductsActionResponses.xlsxDownload(
            TEMPLATE_FILE_NAME,
            brandBulkProductService.createValidationOnlyBulkImportTemplate(requestBrandToken.toToken<BRAND>()),
        )
    }
}
