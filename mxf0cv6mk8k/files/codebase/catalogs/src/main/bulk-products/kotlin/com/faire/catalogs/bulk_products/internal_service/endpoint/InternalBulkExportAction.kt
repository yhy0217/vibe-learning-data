package com.faire.catalogs.bulk_products.internal_service.endpoint

import com.faire.api.ApiException.Companion.notFound
import com.faire.api.common.toValidatedRequiredToken
import com.faire.brand.BrandCatalogLocaleKeyProvider
import com.faire.catalogs.bulk_products.BulkProductsMigratingSharedSetting.ENABLE_WORKATO_BULK_IMPORTS_260827
import com.faire.catalogs.bulk_products.endpoint.BulkProductsActionResponses
import com.faire.catalogs.bulk_products.service.AllProductExport
import com.faire.catalogs.bulk_products.service.BrandBulkProductService
import com.faire.catalogs.bulk_products.service.BrandBulkProductService.ProductExportResponse.Synchronous
import com.faire.common.TokenType.BRAND
import com.faire.core.inject.ActionScoper
import com.faire.core.logging.DoNotLogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.ExternalServiceName
import com.faire.core.session.ExternalServiceSession
import com.faire.core.session.seedMap
import com.faire.localization.CurrentUserEntity
import com.faire.localization.LocaleKey
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.settings.Settings
import com.faire.testing.OpenForTesting
import com.faire.users.InternalUserIdentityClient
import com.faire.webserver.Deadline
import com.faire.xlsx.columns.filters.ExportColumnFilters
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.Get
import misk.web.PathParam
import misk.web.Response
import misk.web.ResponseBody
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import java.util.concurrent.TimeUnit

private const val EXPORT_FILE_NAME = "faire-products.xlsx"

/**
 * Downloads a brand's catalog for Workato. Automated callers cannot receive the async export email.
 */
@Singleton
@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
@OpenForTesting
internal class InternalBulkExportAction @Inject constructor(
    private val brandBulkProductService: BrandBulkProductService,
    private val internalUserIdentityClient: InternalUserIdentityClient,
    private val catalogLocaleDataLoader: BrandCatalogLocaleKeyProvider.DataLoader,
    private val settings: Settings,
    private val actionScoper: ActionScoper,
) : WebAction {
    @Get("/api/catalogs/internal/bulk-imports/brands/{brand_token}/export")
    @ResponseContentType("application/octet-stream")
    @ExternalServiceSession(allowedServices = [ExternalServiceName.WORKATO])
    @Deadline(1, TimeUnit.MINUTES)
    @EndpointPriority(Priority.LOW)
    @DoNotLogRequest
    fun exportBrandCatalog(
        @PathParam("brand_token") brandTokenString: String,
    ): Response<ResponseBody> {
        val brandToken = brandTokenString.toValidatedRequiredToken<BRAND>()
        if (!settings.get(brandToken, ENABLE_WORKATO_BULK_IMPORTS_260827)) throw notFound()

        val catalogLocaleKey = catalogLocaleDataLoader.getDefaultCatalogBuildLocaleKey(brandToken) ?: LocaleKey.ENGLISH
        return actionScoper.executeWithOverridingData(
            CurrentUserEntity.Brand(brandToken).seedMap() + catalogLocaleKey.seedMap(),
        ) {
            val export = brandBulkProductService.exportProducts(
                brandToken = brandToken,
                userToken = internalUserIdentityClient.robotUserToken,
                productExport = AllProductExport,
                columnFilters = ExportColumnFilters(taxonomyTypes = null, brandToken = brandToken),
                allowAsync = false,
            ) as Synchronous
            BulkProductsActionResponses.xlsxDownload(EXPORT_FILE_NAME, export.xlsxStreamWriter)
        }
    }
}
