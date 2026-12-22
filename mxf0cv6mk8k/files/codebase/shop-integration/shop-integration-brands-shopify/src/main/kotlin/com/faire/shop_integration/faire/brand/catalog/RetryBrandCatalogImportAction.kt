package com.faire.shop_integration.faire.brand.catalog

import com.faire.common.Token
import com.faire.common.TokenType.FAIRE_SYNC_CATALOG_IMPORT
import com.faire.common.toToken
import com.faire.core.cache.WireAdapter
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.LogRequest
import com.faire.core.logging.RateLimitAccessLogging
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.persistence.Transactor
import com.faire.proto.data.UserRole
import com.faire.shop_integration.BrandCatalogImport
import com.faire.shop_integration.RetryBrandCatalogImportRequest
import com.faire.shop_integration.faire.brand.BrandLinkScoping
import com.faire.shop_integration.link.brand.BrandLinkManager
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
internal class RetryBrandCatalogImportAction @Inject constructor(
    private val brandLinkManager: BrandLinkManager,
    private val linkScoping: BrandLinkScoping,
    private val transactor: Transactor,
    private val jobPublisher: JobPublisher,
    private val wireAdapter: WireAdapter,
) : WebAction {

    @Post("$API_BRAND_PATH/catalog-import/retry")
    @RequestContentType(MediaTypes.APPLICATION_JSON)
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @RateLimitAccessLogging(ratePerSecond = 10)
    @UserSession(allowedRoles = [UserRole.MAKER])
    @LogRequest
    fun retryImport(
        @RequestBody request: RetryBrandCatalogImportRequest,
    ): BrandCatalogImport {
        brandLinkManager.verifyStateIsLinked()
        validateRequest(request)

        return retryImport(request.token!!.toToken())
    }

    private fun retryImport(token: Token<FAIRE_SYNC_CATALOG_IMPORT>): BrandCatalogImport {
        val brandLinkId = linkScoping.brandLinkId
        val brandLinkToken = linkScoping.brandLinkToken
        return transactor.callPrimary { session ->
            val dbImport = BrandCatalogImportQueries.findByToken(session, brandLinkId, token)

            if (!dbImport.isRetriable()) {
                throw BadRequestException("Can not retry import in state ${dbImport.state}")
            }

            dbImport.markRetry()
            session.save(dbImport)

            jobPublisher.publish(BrandCatalogImportJob(brandLinkToken, dbImport.token))

            wireAdapter.toWire(dbImport)
        }
    }

    private fun validateRequest(request: RetryBrandCatalogImportRequest) {
        if (request.token.isNullOrEmpty()) {
            throw BadRequestException("token must be specified")
        }
    }
}
