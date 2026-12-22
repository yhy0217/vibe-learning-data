package com.faire.shop_integration.link.brand

import com.faire.api.ApiException.Companion.badRequest
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER_POS_LINK
import com.faire.common.TokenType.USER
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.persistence.load
import com.faire.proto.data.PosIntegrationSource.SHOPIFY_SALES_CHANNEL_BRAND
import com.faire.settings.Settings
import com.faire.settings.ShopIntegrationSetting.ENABLE_BRAND_SHOPIFY_IMPORT_RULE_DEFAULTS_261116
import com.faire.shop_integration.BrandCatalogImport
import com.faire.shop_integration.BrandLinkSetupStage
import com.faire.shop_integration.OrderCancellationSyncPreference
import com.faire.shop_integration.PosLink
import com.faire.shop_integration.PosLink.PosLinkState
import com.faire.shop_integration.ShopifySalesChannelBannerType.SUCCESSFUL_INSTALLATION
import com.faire.shop_integration.ShopifySalesChannelBannerType.SUCCESSFUL_MIGRATION
import com.faire.shop_integration.ShopifySalesChannelBannerType.SUCCESSFUL_PRODUCT_AUTO_PUBLISHING_MIGRATION
import com.faire.shop_integration.faire.brand.BrandLinkScoping
import com.faire.shop_integration.faire.brand.FaireBrandBlacklistQueries
import com.faire.shop_integration.faire.brand.FaireBrandQueries
import com.faire.shop_integration.faire.brand.catalog.import_rules.ImportRulesService
import com.faire.shop_integration.faire.brand.catalog.sync.ProductAutoCreationAndStatusSyncReleaseHelper
import com.faire.shop_integration.faire.brand.order_match.FaireBrandOrderMatchQueries
import com.faire.shop_integration.link.brand.DbBrandLink.BrandLinkState
import com.faire.shop_integration.link.brand.DbBrandLink.Companion.ACTIVE_STATES
import com.faire.shop_integration.pos.shopify.ShopifyStoreId
import com.faire.shop_integration.shopify_sales_channel.ShopifySalesChannelBannerService
import com.faire.shop_integration.shopify_sales_channel.ShopifySalesChannelPosLinkFetcher
import com.faire.shop_integration.shopify_sales_channel.ShopifySalesChannelPosLinkResolver
import com.faire.shop_integration.syncpos.PosLinkLifecycleManager
import com.faire.shop_integration.syncpos.common.persistence.DbPosLink
import com.faire.shop_integration.syncpos.common.persistence.PosLinkQueries
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.BRAND_SHOPIFY_SETUP)

/**
 * Mediates access to a brand's pos link(s).
 *
 * Currently, a brand can only have 1 linked POS.
 */
@Singleton
internal class BrandLinkManager @Inject internal constructor(
    private val jobPublisher: JobPublisher,
    private val brandLinkFactory: DbBrandLink.Factory,
    private val brandLinkDefaultUserInfoFactory: DbBrandLinkDefaultUserInfo.Factory,
    private val transactor: Transactor,
    private val linkScoping: BrandLinkScoping,
    private val posLinkLifecycleManager: PosLinkLifecycleManager,
    private val shopifySalesChannelPosLinkFetcher: ShopifySalesChannelPosLinkFetcher,
    private val brandInboundApplicationLinkManager: BrandInboundApplicationLinkManager,
    private val productAutoCreationAndStatusSyncReleaseHelper: ProductAutoCreationAndStatusSyncReleaseHelper,
    private val shopifySalesChannelBannerService: ShopifySalesChannelBannerService,
    private val importRulesService: ImportRulesService,
    private val settings: Settings,
    private val clock: Clock,
) {

    fun verifyStateIsLinked() {
        val state = linkScoping.linkState
        if (state != BrandLinkState.LINKED) {
            throw badRequest("$state is not LINKED")
        }
    }

    fun getAllPosLinks(): List<PosLink> {
        val brandToken = linkScoping.faireBrandToken

        return transactor.callReplicaReadOnly { session ->
            val dbPosLinks = BrandLinkQueries.findAllPosLinkForBrand(session, brandToken)
            dbPosLinks.map { it.toWire() }
        }
    }

    fun linkBrandToShopifySalesChannelPosLink(
        brandToken: Token<BRAND>,
        shopifyStoreId: ShopifyStoreId,
        userToken: Token<USER>,
    ): Token<RETAILER_POS_LINK> {
        return transactor.callPrimary { session ->
            /**
             * Look up installed App - pos link
             * TODO(Ziqi): Look up integration pos link only after Shopify review
             * there are 6-7 installs on the App (staging), they don't have the new DbintegrationPosLink,
             * so adding this fullback to make sure those 6-7 installs can link Faire account
             */
            val posLinkId = shopifySalesChannelPosLinkFetcher.getPosLinkId(session, shopifyStoreId)
            val dbPosLink = posLinkId?.let { PosLinkQueries.findById(session, it) }
            if (dbPosLink == null) {
                logger.warn { "No active Shopify sales channel pos link exists. [merchantId=${shopifyStoreId.merchantId}]" }
                throw badRequest("Faire Sales Channel App is not installed.")
            }
            if (dbPosLink.linkState == PosLinkState.UNLINKED) {
                logger.warn {
                    "Shopify sales channel pos link is not active. [merchantId=${shopifyStoreId.merchantId}] " +
                        "[posLinkId=${dbPosLink.id}] [linkState=${dbPosLink.linkState}] [unlinkReason=${dbPosLink.unlinkReason}]"
                }
                throw badRequest("Faire Sales Channel App is installed but the Shopify store link is inactive.")
            }

            val dbExistingBrandLink = BrandLinkQueries.findByPosLinkTokenAndBrandToken(session, dbPosLink.token, brandToken)
            if (dbExistingBrandLink != null) {
                // Backfill the write-once default user row that relinked legacy brand links may be missing.
                brandLinkDefaultUserInfoFactory.createIfAbsent(session, dbExistingBrandLink.id, userToken)

                val relinked = relinkExistingBrandLink(session, dbPosLink, dbExistingBrandLink)
                if (!relinked) {
                    return@callPrimary dbPosLink.token
                }
            } else {
                val dbBrandLink = validateAndCreateNewBrandLink(
                    session = session,
                    dbPosLink = dbPosLink,
                    brandToken = brandToken,
                    userToken = userToken,
                )
                productAutoCreationAndStatusSyncReleaseHelper.recordReleaseStatusForNewBrandLink(
                    session = session,
                    dbBrandLink = dbBrandLink,
                )
                processBannersForLink(session, dbBrandLink)
                if (productAutoCreationAndStatusSyncReleaseHelper.isReleasedForBrand(brandToken)) {
                    dbBrandLink.importProductsToFaireAs = BrandCatalogImport.ProductCreationLifecycleState.PUBLISHED
                }
            }

            unlinkBrandInboundApplicationLinks(session, shopifyStoreId, dbPosLink)

            return@callPrimary dbPosLink.token
        }
    }

    /**
     * Relink an existing brand link to a new Shopify sales channel pos link.
     *
     * @return true if the brand link was relinked, false if the brand link was already in an active state
     */
    fun relinkExistingBrandLink(
        session: WriteSession,
        dbPosLink: DbPosLink,
        dbExistingBrandLink: DbBrandLink,
    ): Boolean {
        if (dbExistingBrandLink.linkState in ACTIVE_STATES) {
            logger.info {
                "Ignoring link attempt since Brand Link already exists between " +
                    "[merchantId=${dbPosLink.merchantId}] and [brandLink=${dbExistingBrandLink.token}]"
            }
            return false
        }

        validateAndRelinkExistingBrandLink(
            session = session,
            dbPosLink = dbPosLink,
            dbExistingBrandLink = dbExistingBrandLink,
        )
        processBannersForLink(session, dbExistingBrandLink)
        return true
    }

    // When expression already lists out all Enums, this is to bypass a detekt bug
    @Suppress("MissingWhenCase")
    fun unlinkFromShopifySalesChannel() {
        transactor.callPrimary { session ->
            val brandToken = linkScoping.faireBrandToken
            val activeBrandLinks = BrandLinkQueries.findAllActiveByBrandToken(session, brandToken)

            if (activeBrandLinks.size > 1) {
                logger.warn {
                    "Found ${activeBrandLinks.size} active brand_links during disconnect " +
                        "[brand=$brandToken, tokens=${activeBrandLinks.map { it.token }}]"
                }
            }

            for (dbBrandLink in activeBrandLinks) {
                when (dbBrandLink.linkState) {
                    BrandLinkState.LINKING -> {
                        unlink(session, dbBrandLink)
                    }
                    BrandLinkState.LINKED -> {
                        posLinkLifecycleManager.moveStateFromLinkedToLinking(session, dbBrandLink.pos_link)
                        unlink(session, dbBrandLink)
                    }
                    BrandLinkState.UNLINKED -> {}
                }
            }
        }
    }

    private fun processBannersForUnlink(session: WriteSession, dbBrandLink: DbBrandLink) {
        shopifySalesChannelBannerService.dismissBannerInSession(
            session,
            clock.currentInstant(),
            SUCCESSFUL_MIGRATION,
            dbBrandLink,
        )
        if (productAutoCreationAndStatusSyncReleaseHelper.isReleasedForBrandLink(session, dbBrandLink)) {
            shopifySalesChannelBannerService.dismissBannerInSession(
                session,
                clock.currentInstant(),
                SUCCESSFUL_PRODUCT_AUTO_PUBLISHING_MIGRATION,
                dbBrandLink,
            )
        }
    }

    private fun processBannersForLink(session: WriteSession, dbBrandLink: DbBrandLink) {
        if (productAutoCreationAndStatusSyncReleaseHelper.isReleasedForBrandLink(session, dbBrandLink)) {
            shopifySalesChannelBannerService.createOrResetBanner(session, dbBrandLink, SUCCESSFUL_INSTALLATION)
        }
    }

    fun unlink(session: WriteSession, dbBrandLink: DbBrandLink) {
        if (dbBrandLink.linkState == BrandLinkState.UNLINKED) return

        dbBrandLink.resetSetupStage()
        dbBrandLink.resetIntegrationOnboardingStage()
        turnOffBrandAutomationSettings(session, dbBrandLink)
        cancelManualOrderPushes(session, dbBrandLink)
        processBannersForUnlink(session, dbBrandLink)
        dbBrandLink.moveToUnlinkedState()
        logger.info("Unlink brand link for Faire brand [token = ${dbBrandLink.faire_brand.token}]")
    }

    // When expression already lists out all Enums, this is to bypass a detekt bug
    @Suppress("MissingWhenCase")
    fun retrySetupJob() {
        transactor.callPrimary { session ->
            val dbBrandLink = session.load(linkScoping.brandLinkId)
            when (dbBrandLink.linkState) {
                BrandLinkState.LINKING -> {
                    if (dbBrandLink.setupStage != BrandLinkSetupStage.FAILED) {
                        throw badRequest("Cannot retry linking, the initial setup is still running.")
                    }
                    jobPublisher.publish(ShopifySalesChannelBrandSetupJob(dbBrandLink.token, relink = true))
                }
                BrandLinkState.LINKED -> throw badRequest("Cannot retry linking, the initial setup already completed.")
                BrandLinkState.UNLINKED -> throw badRequest("Cannot retry linking, Faire brand is disconnected.")
            }
        }
    }

    private fun turnOffBrandAutomationSettings(session: WriteSession, dbBrandLink: DbBrandLink) {
        dbBrandLink.resetInventorySync()
        dbBrandLink.disablePushPrices()
        dbBrandLink.disableContentSync()
        session.save(dbBrandLink)
    }

    private fun cancelManualOrderPushes(session: WriteSession, dbBrandLink: DbBrandLink) {
        // cancel all manual order pushes so they don't get picked up if the brand re-links
        val posType = dbBrandLink.pos_link.posType
        val orderMatchesForManualPush = FaireBrandOrderMatchQueries.findOrderMatchesForManualPush(
            session = session,
            brandLinkId = dbBrandLink.id,
            posType = posType,
        )
        for (orderMatch in orderMatchesForManualPush) {
            orderMatch.cancelManualPush()
            session.save(orderMatch)
        }
    }

    fun validateBrandIsNotBlacklisted(session: ReadSession, brandToken: Token<BRAND>) {
        if (FaireBrandBlacklistQueries.isBlacklistedFromBeingActive(session, brandToken)) {
            logger.info { "Refusing Shopify sales channel link for blacklisted brand [brand=$brandToken]" }
            throw badRequest("The Faire brand is not eligible to connect to Faire Shopify integration.")
        }
    }

    private fun validateBrandLinkLinkability(
        session: WriteSession,
        brandToken: Token<BRAND>,
        posLinkToken: Token<RETAILER_POS_LINK>,
    ) {
        validateBrandIsNotBlacklisted(session, brandToken)

        if (BrandLinkQueries.activeExistsByPosToken(session, posLinkToken)) {
            throw badRequest("The Shopify Store is already connected to another Faire Brand.")
        }

        if (BrandLinkQueries.activeExistsByBrandTokenAndPosSource(session, brandToken, SHOPIFY_SALES_CHANNEL_BRAND)) {
            throw badRequest("The Faire brand is already connected to Faire Shopify integration.")
        }
    }

    /**
     * [ShopifySalesChannelBrandSetupJob] finishes by advancing the pos link from LINKING to LINKED,
     * which requires it to still be LINKING. Resolution can hand back an already-LINKED pos link
     * when it is the live sibling of a diverged integration pointer, so move it back to LINKING
     * before queuing setup. Only safe once [validateBrandLinkLinkability] has established that no
     * active brand link holds this pos link.
     */
    private fun moveToLinkingForSetup(session: WriteSession, dbPosLink: DbPosLink) {
        if (dbPosLink.linkState == PosLinkState.LINKED) {
            posLinkLifecycleManager.moveStateFromLinkedToLinking(session, dbPosLink)
        }
    }

    /**
     * The application link is created against whichever pos link existed at signup and is never
     * migrated, so on a store whose pointer has diverged it can sit on either row. Clearing only the
     * resolved row would leave the pointer's row `LINKED`, which
     * `ShopifySalesChannelService.getBrandAppInstallationStatusAndInboundApplicationToken` reads and
     * would then report as a still-pending application for a store that just linked a brand.
     */
    private fun unlinkBrandInboundApplicationLinks(
        session: WriteSession,
        shopifyStoreId: ShopifyStoreId,
        dbResolvedPosLink: DbPosLink,
    ) {
        val posLinkTokens = setOfNotNull(
            dbResolvedPosLink.token,
            ShopifySalesChannelPosLinkResolver.findPointerPosLink(session, shopifyStoreId)?.token,
        )
        for (posLinkToken in posLinkTokens) {
            brandInboundApplicationLinkManager.unlinkBrandInboundApplicationLinkIfExists(session, posLinkToken)
        }
    }

    private fun validateAndRelinkExistingBrandLink(
        session: WriteSession,
        dbPosLink: DbPosLink,
        dbExistingBrandLink: DbBrandLink,
    ) {
        val brandToken = dbExistingBrandLink.faire_brand.token
        validateBrandLinkLinkability(session, brandToken, dbPosLink.token)
        moveToLinkingForSetup(session, dbPosLink)

        dbExistingBrandLink.moveToLinkingState()
        jobPublisher.publish(ShopifySalesChannelBrandSetupJob(dbExistingBrandLink.token, relink = true))
    }

    private fun validateAndCreateNewBrandLink(
        session: WriteSession,
        dbPosLink: DbPosLink,
        brandToken: Token<BRAND>,
        userToken: Token<USER>,
    ): DbBrandLink {
        validateBrandLinkLinkability(session, brandToken, dbPosLink.token)
        moveToLinkingForSetup(session, dbPosLink)

        // create the brand link, move the pos link state from LINKING to LINKED
        val dbNewBrandLink = brandLinkFactory.create(
            session = session,
            dbPosLink = dbPosLink,
            dbFaireBrand = FaireBrandQueries.findByToken(session, brandToken),
            automaticSkuMatching = true,
            pushOrders = true,
            pushPrices = true,
            orderCancellationSyncPreference = OrderCancellationSyncPreference.FAIRE_TO_INTEGRATION_AND_INTEGRATION_TO_FAIRE,
            outOfStockPolicySync = true,
            importProductsToFaireAsPublished = productAutoCreationAndStatusSyncReleaseHelper.isReleasedForBrand(brandToken),
        )
        brandLinkDefaultUserInfoFactory.createIfAbsent(session, dbNewBrandLink.id, userToken)
        if (settings.get(brandToken, ENABLE_BRAND_SHOPIFY_IMPORT_RULE_DEFAULTS_261116)) {
            importRulesService.createMissingDefaults(session, dbNewBrandLink)
        }
        jobPublisher.publish(ShopifySalesChannelBrandSetupJob(dbNewBrandLink.token, relink = false))
        return dbNewBrandLink
    }
}
