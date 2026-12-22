package com.faire.carts.issues.auto_resolution

import com.faire.carts.CartSetting.ENABLE_PREPACK_PACK_LEVEL_STOCK_ISSUE_261014
import com.faire.carts.issues.CartItemIssueTranslationKeys
import com.faire.carts.persistence.BrandCartQueries
import com.faire.carts.persistence.CartItemIssueResolutionQueries
import com.faire.carts.persistence.CartItemQueries
import com.faire.carts.persistence.CrdbConstants
import com.faire.carts.persistence.DbCartItem
import com.faire.carts.persistence.DbCartItemIssue
import com.faire.carts.persistence.DbCartItemIssueResolution
import com.faire.carts.persistence.DbCartItemIssueResolutionTable
import com.faire.carts.persistence.DbCartItemTable
import com.faire.common.Token
import com.faire.common.TokenType.BRAND_CART
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.filterNotNullKeys
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.proto.data.CartItemIssue
import com.faire.proto.data.CartItemIssue.Reason.INSUFFICIENT_STOCK
import com.faire.settings.Settings
import com.faire.yawn.project.YawnProjections
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.CART)

@Singleton
internal class AutoResolutionRecordManager @Inject constructor(
    private val transactor: Transactor,
    private val dbCartItemIssueResolutionFactory: DbCartItemIssueResolution.Factory,
    private val settings: Settings,
) {
    fun createResolutionRecord(
        session: WriteSession,
        brandCartToken: Token<BRAND_CART>,
        dbCartItemIssue: DbCartItemIssue,
        resolutionType: ResolutionType,
        metadata: CartItemIssueMetadata?,
    ) {
        val dbCartItemResolution = CartItemIssueResolutionQueries.findByCartItemTokenAndOriginalIssueReason(
            session = session,
            cartItemToken = dbCartItemIssue.cid.cartItemToken,
            originalIssueReason = dbCartItemIssue.reason,
        )
        if (dbCartItemResolution != null) {
            logger.info(
                "dbCartItemIssue.cartItem.singleItemPrice:${dbCartItemIssue.cartItem.singleItemPrice}, " +
                    "dbCartItemResolution.metadata.originalPrice: ${dbCartItemResolution.metadata?.originalPrice}, " +
                    "singleItemPrice == originalPrice: " +
                    "${dbCartItemResolution.metadata?.originalPrice == dbCartItemIssue.cartItem.singleItemPrice}",
            )
            if (dbCartItemResolution.matchesOriginalData(session, dbCartItemIssue.cartItem)) {
                dbCartItemResolution.isReadyForCleanUp = true
                session.update(dbCartItemResolution)
            }
            return
        }

        markSupersededResolutionRecordsForCleanup(session, dbCartItemIssue.cid.cartItemToken, resolutionType)

        val cartItem = dbCartItemIssue.cartItem
        val isPackLevelStockIssue = dbCartItemIssue.reason == INSUFFICIENT_STOCK &&
            cartItem.productCollectionToken != null &&
            settings.get(cartItem.brandToken, ENABLE_PREPACK_PACK_LEVEL_STOCK_ISSUE_261014)
        val stringKey = if (isPackLevelStockIssue) {
            CartItemIssueTranslationKeys.PRE_PACK_INSUFFICIENT_STOCK_RESOLVED
        } else {
            CartItemIssueTranslationKeys.getTranslationKey(dbCartItemIssue.reason)
        }

        dbCartItemIssueResolutionFactory.create(
            session = session,
            brandCartToken = brandCartToken,
            cartItemToken = dbCartItemIssue.cid.cartItemToken,
            originalIssueReason = dbCartItemIssue.reason,
            type = resolutionType,
            stringKey = stringKey,
            metadata = metadata,
        )
    }

    fun markResolutionRecordsForBrandCartAsReadyForDeletion(brandCartToken: Token<BRAND_CART>) {
        transactor.callPrimary { session ->
            val cartItemTokens = CartItemQueries.getCartItemTokensForBrandCarts(
                session = session,
                brandCartTokens = listOf(brandCartToken),
                onlyPositiveQuantityItems = false,
            )[brandCartToken] ?: return@callPrimary

            val dbCartItemResolutions = cartItemTokens
                .asSequence()
                .chunked(CrdbConstants.IN_CLAUSE_CHUNK_SIZE)
                .flatMap { chunk ->
                    CartItemIssueResolutionQueries.findAllByCartItemTokens(session, chunk)
                        .values
                        .asSequence()
                        .flatten()
                }
                .toList()

            markResolutionRecordsAsReadyForDeletion(session, dbCartItemResolutions)
        }

        refreshBrandCartAutoRemovedResolutionFlags(setOf(brandCartToken))
    }

    fun markResolutionRecordsForItemAsReadyForDeletion(cartItemToken: Token<CART_ITEM>) {
        transactor.callPrimary { session ->
            val dbCartItemResolutions = CartItemIssueResolutionQueries.findAllByCartItemToken(session, cartItemToken)

            logger.info(
                "Marking ${dbCartItemResolutions.size} auto resolution records as ready for cleanup for cart item $cartItemToken",
            )

            markResolutionRecordsAsReadyForDeletion(session, dbCartItemResolutions)
        }

        refreshBrandCartAutoRemovedResolutionFlagForCartItem(cartItemToken)
    }

    fun markResolutionRecordForCartItemAndReasonAsReadyForDeletion(
        cartItemToken: Token<CART_ITEM>,
        reason: CartItemIssue.Reason,
    ) {
        val marked = transactor.callPrimary { session ->
            val record = CartItemIssueResolutionQueries.findByCartItemTokenAndOriginalIssueReason(
                session = session,
                cartItemToken = cartItemToken,
                originalIssueReason = reason,
            ) ?: return@callPrimary false
            markResolutionRecordsAsReadyForDeletion(session, listOf(record))
            true
        }

        if (marked) {
            refreshBrandCartAutoRemovedResolutionFlagForCartItem(cartItemToken)
        }
    }

    fun refreshBrandCartAutoRemovedResolutionFlags(brandCartTokens: Set<Token<BRAND_CART>>) {
        for (tokenChunk in brandCartTokens.chunked(CrdbConstants.IN_CLAUSE_CHUNK_SIZE)) {
            transactor.callPrimary { session ->
                refreshBrandCartAutoRemovedResolutionFlags(session, tokenChunk.toSet())
            }
        }
    }

    fun refreshBrandCartAutoRemovedResolutionFlags(session: WriteSession, brandCartTokens: Set<Token<BRAND_CART>>) {
        for (tokenChunk in brandCartTokens.chunked(CrdbConstants.IN_CLAUSE_CHUNK_SIZE)) {
            val dbBrandCartsByToken = BrandCartQueries.findByTokens(session, tokenChunk).associateBy { it.token }

            val brandCartTokensToResolutionCounts = session.createYawnProjectedCriteria(DbCartItemIssueResolutionTable) { resolutions ->
                addEq(resolutions.isReadyForCleanUp, false)
                addEq(resolutions.type, ResolutionType.ITEM_REMOVED)
                addIn(resolutions.brandCartToken, tokenChunk)

                project(
                    YawnProjections.pair(YawnProjections.groupBy(resolutions.brandCartToken), YawnProjections.count(resolutions.token)),
                )
            }.list().toMap().filterNotNullKeys()

            for (brandCartToken in tokenChunk) {
                val dbBrandCart = dbBrandCartsByToken[brandCartToken] ?: continue
                dbBrandCart.hasActiveRemovalResolution = brandCartTokensToResolutionCounts.getOrElse(brandCartToken) { 0L } > 0

                session.update(dbBrandCart)
            }
        }
    }

    private fun markSupersededResolutionRecordsForCleanup(
        session: WriteSession,
        cartItemToken: Token<CART_ITEM>,
        resolutionType: ResolutionType,
    ) {
        val supersededReasons = getSupersededIssueReasons(resolutionType) ?: return

        val recordsToCleanup = when (supersededReasons) {
            is SupersededIssueReasons.All -> CartItemIssueResolutionQueries.findAllByCartItemToken(session, cartItemToken)
            is SupersededIssueReasons.Specific -> CartItemIssueResolutionQueries.findByCartItemTokenAndOriginalIssueReasons(
                session = session,
                cartItemToken = cartItemToken,
                originalIssueReasons = supersededReasons.reasons,
            )
        }

        markResolutionRecordsAsReadyForDeletion(session, recordsToCleanup)
    }

    private fun markResolutionRecordsAsReadyForDeletion(session: WriteSession, dbCartItemResolutions: List<DbCartItemIssueResolution>) {
        for (resolution in dbCartItemResolutions) {
            resolution.isReadyForCleanUp = true
            session.update(resolution)
        }
    }

    private fun refreshBrandCartAutoRemovedResolutionFlagForCartItem(cartItemToken: Token<CART_ITEM>) {
        val brandCartToken = transactor.callPrimaryReadOnly { session ->
            session.createYawnProjectedCriteria(DbCartItemTable) { cartItems ->
                addEq(cartItems.token, cartItemToken)

                project(cartItems.brandCartToken)
            }.uniqueResult()
        } ?: return

        refreshBrandCartAutoRemovedResolutionFlags(setOf(brandCartToken))
    }
}

/**
 * Returns the set of issue reasons whose resolution records are superseded by the given resolution type.
 * An empty set means ALL existing records are superseded. Null means no superseding occurs.
 */
private fun getSupersededIssueReasons(resolutionType: ResolutionType): SupersededIssueReasons? {
    return when (resolutionType) {
        ResolutionType.TESTER_REMOVED -> SupersededIssueReasons.Specific(setOf(CartItemIssue.Reason.TESTER_WITH_STALE_PRICE))
        ResolutionType.ITEM_REMOVED -> SupersededIssueReasons.All
        ResolutionType.PRICE_UPDATED,
        ResolutionType.QUANTITY_UPDATED,
        ResolutionType.NO_OP,
        ResolutionType.TEST_ONLY,
        -> null
    }
}

private fun DbCartItemIssueResolution.matchesOriginalData(session: WriteSession, dbCartItem: DbCartItem): Boolean {
    val originalMetadata = metadata ?: return false

    return when {
        originalMetadata.originalPrice != null -> dbCartItem.singleItemPrice == originalMetadata.originalPrice
        originalMetadata.originalQuantity != null -> dbCartItem.quantity == originalMetadata.originalQuantity
        originalMetadata.originalTesterPrice != null -> dbCartItem.testerPrice() == originalMetadata.originalTesterPrice
        else -> false
    }
}

private sealed interface SupersededIssueReasons {
    data object All : SupersededIssueReasons
    class Specific(val reasons: Set<CartItemIssue.Reason>) : SupersededIssueReasons
}
