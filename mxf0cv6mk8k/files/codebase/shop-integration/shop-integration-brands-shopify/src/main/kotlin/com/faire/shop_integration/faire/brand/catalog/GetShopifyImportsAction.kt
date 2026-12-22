package com.faire.shop_integration.faire.brand.catalog

import com.faire.common.TokenType.FAIRE_SYNC_CATALOG_IMPORT
import com.faire.common.toToken
import com.faire.core.logging.LogRequest
import com.faire.core.logging.RateLimitAccessLogging
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.persistence.Transactor
import com.faire.persistence.pagination.toPaginationData
import com.faire.proto.data.UserRole
import com.faire.shop_integration.GetShopifyImportsRequest
import com.faire.shop_integration.GetShopifyImportsResponse
import com.faire.shop_integration.faire.brand.BrandLinkScoping
import com.faire.shop_integration.faire.brand.product_match.BrandProductOptionMatchQueries
import com.faire.shop_integration.web.WebConstants.API_BRAND_PATH
import com.faire.yawn.pagination.PageNumber
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.exceptions.BadRequestException
import misk.web.Post
import misk.web.RequestBody
import misk.web.RequestContentType
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes

private const val DEFAULT_PRODUCT_PAGE_NUMBER = 1L
private const val DEFAULT_PRODUCT_PAGE_SIZE = 500L

@Singleton
@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_IMPORT)
internal class GetShopifyImportsAction @Inject constructor(
    private val transactor: Transactor,
    private val linkScoping: BrandLinkScoping,
) : WebAction {
    @Post("$API_BRAND_PATH/shopify-import-products")
    @RequestContentType(MediaTypes.APPLICATION_JSON)
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @RateLimitAccessLogging(ratePerSecond = 10)
    @UserSession(allowedRoles = [UserRole.MAKER])
    @LogRequest
    fun getShopifyImports(
        @RequestBody request: GetShopifyImportsRequest,
    ): GetShopifyImportsResponse {
        val importToken = request.import_token?.toToken<FAIRE_SYNC_CATALOG_IMPORT>()
            ?: throw BadRequestException("Missing import token")

        val pageNumber = request.pagination_data?.pageNumber ?: DEFAULT_PRODUCT_PAGE_NUMBER
        val pageSize = request.pagination_data?.pageSize ?: DEFAULT_PRODUCT_PAGE_SIZE
        val page = PageNumber.oneIndexed(pageNumber) / pageSize

        val paginationResult = transactor.callReplicaReadOnly { session ->
            val importId =
                BrandCatalogImportQueries.findByToken(session, linkScoping.brandLinkId, importToken).id

            BrandProductOptionMatchQueries.findProductTokensByBrandCatalogImportId(
                session = session,
                importId = importId,
                page = page,
            )
        }
        val paginationData = paginationResult.toPaginationData()
        val nextRequest = if (paginationResult.hasNext()) {
            request.copy(pagination_data = paginationResult.page.next().toPaginationData())
        } else {
            null
        }

        return GetShopifyImportsResponse(
            paginationData = paginationData,
            nextRequest = nextRequest,
            product_tokens = paginationResult.results.map { it.id },
        )
    }
}
