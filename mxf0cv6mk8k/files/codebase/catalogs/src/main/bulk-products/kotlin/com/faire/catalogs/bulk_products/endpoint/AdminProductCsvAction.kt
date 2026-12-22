package com.faire.catalogs.bulk_products.endpoint

import com.faire.api.ApiException.Companion.badRequest
import com.faire.api.ApiException.Companion.unauthorized
import com.faire.api.requireRequest
import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.catalogs.bulk_products.BulkProductsServiceSourceChecker
import com.faire.catalogs.bulk_products.admin.product_csv.service.ProductCsvService
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.core.logging.DoNotLogRequest
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionDataProvider
import com.faire.core.session.UserSession
import com.faire.csv.CsvKey
import com.faire.proto.data.CreateProductsFromUploadedCsvRequest
import com.faire.proto.data.ProductCsvUploadSummary
import com.faire.proto.data.UserRole
import com.faire.testing.OpenForTesting
import com.faire.webserver.ExtraMediaTypes
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.Get
import misk.web.PathParam
import misk.web.Post
import misk.web.RequestBody
import misk.web.RequestContentType
import misk.web.Response
import misk.web.ResponseBody
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes
import misk.web.toResponseBody
import okhttp3.MultipartReader
import okio.Buffer

private const val HTTP_NO_CONTENT = 204
private const val CSV_FIELD_NAME = "file"

internal object AdminProductCsvPaths {
    const val PREFIX = "/api/catalogs/admin/brand/{brand_token}"
}

@Singleton
@TagProductArea(ProductArea.CSV_IMPORT)
@OpenForTesting
internal class AdminProductCsvAction @Inject constructor(
    private val productCsvService: ProductCsvService,
    private val sourceChecker: BulkProductsServiceSourceChecker,
    private val sessionDataProvider: SessionDataProvider,
) : WebAction {
    @Get("${AdminProductCsvPaths.PREFIX}/products.csv")
    @ResponseContentType(ExtraMediaTypes.TEXT_CSV)
    @UserSession(allowedRoles = [UserRole.MAKER_EDITOR, UserRole.ADMIN, UserRole.RISK_OPS])
    @RequiredCapabilities([CapabilityEnum.GET_BRAND_INFORMATION])
    fun getProductsCsv(@PathParam("brand_token") requestBrandToken: String): Response<ResponseBody> {
        val buffer = Buffer()
        productCsvService.writeProductCsv(requestBrandToken.toToken(), buffer.outputStream())
        return BulkProductsActionResponses.fileDownload("$requestBrandToken-products.csv", buffer.readByteArray())
    }

    @Post("${AdminProductCsvPaths.PREFIX}/upload-product-csv")
    @RequestContentType(MediaTypes.FORM_DATA)
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @UserSession(allowedRoles = [UserRole.MAKER_EDITOR, UserRole.ADMIN, UserRole.RISK_OPS])
    @RequiredCapabilities([CapabilityEnum.ADMIN_EDIT_PRODUCTS])
    @DoNotLogRequest
    fun uploadProductCsv(
        @PathParam("brand_token") requestBrandToken: String,
        @RequestBody multipartReader: MultipartReader,
    ): ProductCsvUploadSummary {
        val brandToken = requireSourceOfTruth(requestBrandToken)
        val csv = BulkProductsMultipartParts.read(multipartReader, CSV_FIELD_NAME, maxParts = 1).firstOrNull()
            ?: throw badRequest("Please upload a CSV file.")

        return productCsvService.uploadProductCsv(brandToken, csv.bytes.inputStream())
    }

    @Post("${AdminProductCsvPaths.PREFIX}/create-products-from-csv")
    @RequestContentType(MediaTypes.APPLICATION_JSON)
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @UserSession(allowedRoles = [UserRole.MAKER_EDITOR, UserRole.ADMIN, UserRole.RISK_OPS])
    @RequiredCapabilities([CapabilityEnum.ADMIN_EDIT_PRODUCTS])
    @LogRequest
    fun createProductsFromUploadedCsv(
        @PathParam("brand_token") requestBrandToken: String,
        @RequestBody request: CreateProductsFromUploadedCsvRequest,
    ): Response<ResponseBody> {
        val userToken = sessionDataProvider.get()?.userToken ?: throw unauthorized()
        val brandToken = requireSourceOfTruth(requestBrandToken)
        val csvKey = request.csvKey ?: throw badRequest("please specify fileName")

        productCsvService.createProductsFromUploadedCsv(
            authorizedUserToken = userToken,
            brandToken = brandToken,
            csvKey = csvKey,
        )
        return Response(body = "".toResponseBody(), statusCode = HTTP_NO_CONTENT)
    }

    private fun requireSourceOfTruth(requestBrandToken: String): Token<BRAND> {
        val brandToken = requestBrandToken.toToken<BRAND>()
        requireRequest(sourceChecker.isSourceForBrand(brandToken)) {
            "Catalogs is not the bulk products source of truth for $brandToken"
        }
        return brandToken
    }
}

private val CreateProductsFromUploadedCsvRequest.csvKey: CsvKey?
    get() = fileName?.let { CsvKey.FileName(it) } ?: url?.let { CsvKey.Url(it) }
