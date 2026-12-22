package com.faire.shop_integration.faire.brand.admin

import com.faire.api.ApiException.Companion.badRequest
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.persistence.load
import com.faire.shop_integration.BrandLinkSetupStage
import com.faire.shop_integration.faire.brand.BrandLinkScoping
import com.faire.shop_integration.link.brand.DbBrandLink
import com.faire.shop_integration.link.brand.DbBrandLink.BrandLinkState
import com.faire.shop_integration.link.brand.ShopifySalesChannelBrandSetupJob
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val NOT_ACTIVE_MESSAGE = "Cannot reset onboarding: brand link is not active"
private const val SETUP_ALREADY_COMPLETED_MESSAGE =
    "Cannot reset onboarding: the initial setup already completed"
private const val SETUP_STAGE_NOT_FAILED_MESSAGE =
    "Cannot reset onboarding: setup stage is not FAILED"

private val logger = Logger.getLogger(ProductArea.BRAND_SHOPIFY_ADMIN)

@Singleton
@TagProductArea(ProductArea.BRAND_SHOPIFY_ADMIN)
internal class AdminResetShopifyBrandOnboardingService @Inject internal constructor(
    private val brandLinkScoping: BrandLinkScoping,
    private val jobPublisher: JobPublisher,
    private val transactor: Transactor,
) {
    fun resetOnboarding(reason: String, reasonTicketUrl: String) {
        val brandToken = brandLinkScoping.faireBrandToken
        val brandLinkId = brandLinkScoping.brandLinkIdOrNull()
            ?: throw badRequest(NOT_ACTIVE_MESSAGE)

        transactor.callPrimary { session ->
            val dbBrandLink = session.load(brandLinkId)
            when (dbBrandLink.linkState) {
                BrandLinkState.LINKING -> restartInitialSetup(session, dbBrandLink)
                BrandLinkState.LINKED -> throw badRequest(SETUP_ALREADY_COMPLETED_MESSAGE)
                BrandLinkState.UNLINKED -> throw badRequest(NOT_ACTIVE_MESSAGE)
            }
        }

        logger.info {
            "Admin reset Shopify brand onboarding " +
                "[brandToken=$brandToken, reason=$reason, reasonTicketUrl=$reasonTicketUrl]"
        }
    }

    private fun restartInitialSetup(session: WriteSession, dbBrandLink: DbBrandLink) {
        if (dbBrandLink.setupStage != BrandLinkSetupStage.FAILED) {
            throw badRequest(SETUP_STAGE_NOT_FAILED_MESSAGE)
        }

        dbBrandLink.resetIntegrationOnboardingStage()
        session.save(dbBrandLink)

        jobPublisher.publish(ShopifySalesChannelBrandSetupJob(dbBrandLink.token, relink = true))
    }
}
