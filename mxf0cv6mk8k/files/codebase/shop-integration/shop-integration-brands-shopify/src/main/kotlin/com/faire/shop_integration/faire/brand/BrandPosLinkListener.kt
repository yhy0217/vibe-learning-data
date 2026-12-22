package com.faire.shop_integration.faire.brand

import com.faire.api.BadRequestException
import com.faire.common.Token
import com.faire.common.TokenType.RETAILER_POS_LINK
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.proto.data.PosIntegrationSource
import com.faire.shop_integration.PosLink.PosLinkState
import com.faire.shop_integration.link.brand.BrandLinkManager
import com.faire.shop_integration.link.brand.BrandLinkQueries
import com.faire.shop_integration.syncpos.PosLinkLifecycleManager
import com.faire.shop_integration.syncpos.common.persistence.PosLinkQueries
import com.faire.shop_integration.syncpos.listener.PosLinkListener
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.BRAND_SHOPIFY_SETUP)

@Singleton
internal class BrandPosLinkListener @Inject internal constructor(
    private val linkScoping: BrandLinkScoping,
    private val transactor: Transactor,
    private val brandLinkManager: BrandLinkManager,
    private val posLinkLifecycleManager: PosLinkLifecycleManager,
) : PosLinkListener {

    override fun onLinkStateChanged(posLinkToken: Token<RETAILER_POS_LINK>) {
        val brandLinkToken = transactor.callPrimaryReadOnly { session ->
            BrandLinkQueries.findActiveBrandLinkTokenByPosLinkTokenOrNull(session, posLinkToken)
        } ?: return

        linkScoping.inTokenScopedContext(brandLinkToken, false) {
            transactor.callPrimary { session ->
                val dbPosLink = PosLinkQueries.findByToken(session, posLinkToken, excludeUnlinked = false)
                val dbBrandLink = BrandLinkQueries.findByToken(session, brandLinkToken)

                // TODO(Ziqi.Zhang): Publish PosLinkUnlinked event only.
                if (dbPosLink.linkState == PosLinkState.UNLINKED) {
                    brandLinkManager.unlink(session, dbBrandLink)
                }
            }
        }
    }

    override fun onPosLinkRecoveredAccessDetected(posLinkToken: Token<RETAILER_POS_LINK>) {
        transactor.callPrimary { session ->
            /**
             * TODO(Ziqi): Don't move pos link to UNLINKED state when having temp auth failures. Instead, add a new flag to
             * indicate it.
             */
            val dbPosLink = PosLinkQueries.findByToken(session, posLinkToken, excludeUnlinked = false)
            if (dbPosLink.posSource == PosIntegrationSource.FAIRE_MAKER) return@callPrimary

            val unlinkedDbBrandLinks = BrandLinkQueries.findUnlinkedByPosLinkToken(session, posLinkToken)
            if (unlinkedDbBrandLinks.isEmpty()) return@callPrimary

            val relinkableDbBrandLinks = unlinkedDbBrandLinks.filter {
                !BrandLinkQueries.activeExistsByBrandTokenAndPosSource(
                    session,
                    it.faire_brand.token,
                    dbPosLink.posSource,
                ) && !FaireBrandBlacklistQueries.isBlacklistedFromBeingActive(session, it.faire_brand.token)
            }
            val dbBrandLink = relinkableDbBrandLinks.singleOrNull()
            if (dbBrandLink == null) {
                logger.warn {
                    "Skipping recovered access relink, cannot identify a single brand to relink " +
                        "[posLink=$posLinkToken] [unlinked=${unlinkedDbBrandLinks.size}] " +
                        "[relinkable=${relinkableDbBrandLinks.size}] " +
                        "[firstBrandLink=${unlinkedDbBrandLinks.first().token}]"
                }
                return@callPrimary
            }
            val brandToken = dbBrandLink.faire_brand.token
            try {
                logger.info { "Relinking brand $brandToken via recovered Shopify access" }
                posLinkLifecycleManager.relink(session, dbPosLink, dbPosLink.toLinkingData())
                brandLinkManager.relinkExistingBrandLink(session, dbPosLink, dbBrandLink)
            } catch (e: BadRequestException) {
                logger.info { "Can not relink $brandToken due to ${e.message}" }
            }
        }
    }
}
