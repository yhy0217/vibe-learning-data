package com.faire.shop_integration.faire.brand.catalog

import com.faire.common.Token
import com.faire.common.TokenType.FAIRE_SYNC_CATALOG_IMPORT
import com.faire.common.toToken
import com.faire.core.cache.WireAdapter
import com.faire.core.logging.LogRequest
import com.faire.core.logging.RateLimitAccessLogging
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.proto.data.UserRole
import com.faire.shop_integration.BrandCatalogImport
import com.faire.shop_integration.CancelBrandCatalogImportRequest
import com.faire.shop_integration.faire.brand.BrandLinkScoping
import com.faire.shop_integration.link.brand.DbBrandLink
import com.faire.shop_integration.web.WebConstants.API_BRAND_PATH
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.exceptions.BadRequestException
import misk.web.Post
import misk.web.RequestBody
import misk.web.RequestContentType
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes

@Singleton
@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_IMPORT)
internal class CancelBrandCatalogImportAction @Inject constructor(
    private val linkScoping: BrandLinkScoping,
    private val transactor: Transactor,
    private val wireAdapter: WireAdapter,
) : WebAction {

    @Post("$API_BRAND_PATH/catalog-import/cancel")
    @RequestContentType(MediaTypes.APPLICATION_JSON)
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @RateLimitAccessLogging(ratePerSecond = 10)
    @UserSession(allowedRoles = [UserRole.MAKER])
    @LogRequest
    fun cancelImport(
        @RequestBody request: CancelBrandCatalogImportRequest,
    ): BrandCatalogImport {
        validateRequest(request)

        return cancelImport(request.token!!.toToken(), linkScoping.brandLinkId)
    }

    private fun cancelImport(token: Token<FAIRE_SYNC_CATALOG_IMPORT>, brandLinkId: Id<DbBrandLink>): BrandCatalogImport {
        return transactor.callPrimary { session ->
            val dbImport = BrandCatalogImportQueries.findByToken(session, brandLinkId, token)

            if (!dbImport.isCancellable()) {
                throw BadRequestException("Can not cancel import in state ${dbImport.state}")
            }

            dbImport.markCancelled()
            session.save(dbImport)

            wireAdapter.toWire(dbImport)
        }
    }

    private fun validateRequest(request: CancelBrandCatalogImportRequest) {
        if (request.token.isNullOrEmpty()) {
            throw BadRequestException("token must be specified")
        }
    }
}
