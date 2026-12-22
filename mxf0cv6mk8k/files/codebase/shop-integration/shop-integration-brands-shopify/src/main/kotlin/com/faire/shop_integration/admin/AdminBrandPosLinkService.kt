package com.faire.shop_integration.admin

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.USER
import com.faire.common.toToken
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.Transactor
import com.faire.proto.data.PosIntegrationSource.SHOPIFY_SALES_CHANNEL_BRAND
import com.faire.shop_integration.AdminCreateBrandPosLinkRequest
import com.faire.shop_integration.AdminCreateBrandPosLinkResponse
import com.faire.shop_integration.RetailerPosTypeEnum.RetailerPosType
import com.faire.shop_integration.faire.brand.FaireBrandQueries
import com.faire.shop_integration.link.brand.BrandLinkManager
import com.faire.shop_integration.link.brand.BrandLinkQueries
import com.faire.shop_integration.link.brand.DbBrandLink
import com.faire.shop_integration.pos.shopify.ShopifyStoreId
import com.faire.shop_integration.syncpos.LinkingData
import com.faire.shop_integration.syncpos.PosLinkLifecycleManager
import com.faire.shop_integration.syncpos.common.persistence.DbIntegrationPosLinkPointer
import com.faire.shop_integration.syncpos.common.persistence.DbIntegrationPosLinkPointer.IntegrationType
import com.faire.shop_integration.syncpos.common.persistence.PosLinkQueries
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.Instant

private val logger = Logger.getLogger(ProductArea.FAIRESYNC)

@Singleton
internal class AdminBrandPosLinkService @Inject constructor(
    private val transactor: Transactor,
    private val posLinkLifecycleManager: PosLinkLifecycleManager,
    private val dbIntegrationPosLinkPointerFactory: DbIntegrationPosLinkPointer.Factory,
    private val brandLinkManager: BrandLinkManager,
    private val clock: Clock,
) {

    internal fun createBrandPosLink(
        request: AdminCreateBrandPosLinkRequest,
        userToken: Token<USER>,
    ): AdminCreateBrandPosLinkResponse {
        val brandToken = request.brandToken!!.toToken<BRAND>()
        val posType = request.posType!!
        val merchantId = request.merchantId!!

        check(posType == RetailerPosType.SHOPIFY) {
            "Brand pos links must use SHOPIFY (got $posType); brands have no other integration."
        }

        logger.info(
            "Admin creating POS link for brand",
            mapOf(
                "brandToken" to brandToken,
                "posType" to posType,
                "merchantId" to merchantId,
            ),
        )

        val dbPosLinkToken = transactor.callPrimary { session ->
            FaireBrandQueries.findByToken(session, brandToken)
            brandLinkManager.validateBrandIsNotBlacklisted(session, brandToken)
            val existingLink = BrandLinkQueries.findActiveByBrandToken(session, brandToken)
            if (existingLink != null) {
                error("Brand $brandToken already has an active POS link: ${existingLink.token}")
            }

            val linkingData = createBrandLinkingData(request)
            val dbPosLink = posLinkLifecycleManager.createLink(
                session = session,
                posType = posType,
                linkingData = linkingData,
            )
            dbIntegrationPosLinkPointerFactory.create(
                session = session,
                merchantId = merchantId,
                dbPosLink = dbPosLink,
                integrationType = IntegrationType.SHOPIFY_BRAND,
            )
            dbPosLink.token
        }

        brandLinkManager.linkBrandToShopifySalesChannelPosLink(
            brandToken = brandToken,
            shopifyStoreId = ShopifyStoreId.fromMerchantId(merchantId),
            userToken = userToken,
        )

        // Advance to LINKED so admin-restored brands are immediately usable. The setup job
        // published above still runs against the live Shopify state to (re)subscribe webhooks
        // and pull fresh data.
        val response = transactor.callPrimary { session ->
            val dbPosLink = PosLinkQueries.findByToken(session, dbPosLinkToken)
            val dbBrandLink = BrandLinkQueries.findActiveByBrandToken(session, brandToken)
                ?: error("Brand link was not created for brand $brandToken")

            posLinkLifecycleManager.advanceStateFromLinkingToLinked(session, dbPosLink)
            dbBrandLink.moveToLinkedState()
            session.save(dbBrandLink)

            AdminCreateBrandPosLinkResponse(
                posLinkToken = dbPosLink.token.id,
                brandLinkToken = dbBrandLink.token.id,
            )
        }

        logger.info(
            "Admin created brand POS link",
            mapOf(
                "brandToken" to brandToken,
                "posLinkToken" to response.posLinkToken!!,
                "brandLinkToken" to response.brandLinkToken!!,
            ),
        )

        return response
    }

    private fun createBrandLinkingData(
        request: AdminCreateBrandPosLinkRequest,
    ): LinkingData {
        val accessTokenExpiresAt = request.accessTokenExpiresAt?.let { Instant.ofEpochMilli(it) }
        val refreshTokenExpiresAt = request.refreshTokenExpiresAt?.let { Instant.ofEpochMilli(it) }

        return LinkingData(
            source = SHOPIFY_SALES_CHANNEL_BRAND,
            merchantId = request.merchantId!!,
            accessToken = request.accessToken!!,
            accessTokenExpiresAt = accessTokenExpiresAt,
            accessRefreshToken = request.refreshToken,
            accessRefreshTokenExpiresAt = refreshTokenExpiresAt,
            abilities = DbBrandLink.SHOPIFY_SALES_CHANNEL_DEFAULT_ABILITIES,
            appInstalledAt = clock.currentInstant(),
        )
    }
}
