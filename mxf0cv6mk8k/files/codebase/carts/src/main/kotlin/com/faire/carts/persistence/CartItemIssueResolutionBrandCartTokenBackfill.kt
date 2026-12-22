package com.faire.carts.persistence

import com.faire.backfila.client.BackfillConfig
import com.faire.carts.issues.auto_resolution.AutoResolutionRecordManager
import com.faire.carts.issues.auto_resolution.ResolutionType
import com.faire.carts.persistence.CartItemIssueResolutionBrandCartTokenBackfill.Parameters
import com.faire.common.Token
import com.faire.common.TokenType.BRAND_CART
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.TokenType.CART_ITEM_ISSUE_RESOLUTION
import com.faire.common.mapToSet
import com.faire.core.common.NeverNotify
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.persistence.entity_backfill.YawnKeyedBackfill
import com.faire.yawn.criteria.builder.EntityYawnQueryBuilder
import com.faire.yawn.project.YawnProjections
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.CART)

/**
 * Fills [DbCartItemIssueResolution.brandCartToken] on legacy resolutions that were written without it, using the brand
 * cart the resolution's cart item currently belongs to. Then refreshes [DbBrandCart.hasActiveRemovalResolution] for those
 * brand carts, since [AutoResolutionRecordManager.refreshBrandCartAutoRemovedResolutionFlags] only counts resolutions by
 * their brand cart token and leaves brand carts whose removals are all legacy unflagged.
 *
 * The token writes and the flag refresh share one transaction: a retried batch only selects resolutions that still have
 * no token, so a refresh that failed after the writes committed would never be retried.
 *
 * New resolutions always set the token, so this only needs to run once. Re-running it is harmless.
 */
@Singleton
@TagProductArea(ProductArea.CART)
@NeverNotify
internal class CartItemIssueResolutionBrandCartTokenBackfill @Inject constructor(
    private val transactor: Transactor,
    private val autoResolutionRecordManager: AutoResolutionRecordManager,
) : YawnKeyedBackfill<DbCartItemIssueResolution, Token<CART_ITEM_ISSUE_RESOLUTION>, Parameters>() {

    override fun primaryKeyName(): String = "token"

    override fun primaryKeyHibernateName(): String = "token"

    override fun criteria(
        session: ReadSession,
        config: BackfillConfig<Parameters>,
    ): EntityYawnQueryBuilder<DbCartItemIssueResolution, *> {
        return session.createYawnCriteria(DbCartItemIssueResolutionTable) { resolutions ->
            addIsNull(resolutions.brandCartToken)
            if (config.parameters.onlyActiveItemRemoved) {
                addEq(resolutions.type, ResolutionType.ITEM_REMOVED)
                addEq(resolutions.isReadyForCleanUp, false)
            }
            if (config.parameters.cartItemTokens.isNotEmpty()) {
                addIn(resolutions.cartItemToken, config.parameters.cartItemTokens)
            }
        }
    }

    override fun runBatch(keys: List<Token<CART_ITEM_ISSUE_RESOLUTION>>, config: BackfillConfig<Parameters>) {
        transactor.callPrimary { session ->
            val resolutions = session.createYawnCriteria(DbCartItemIssueResolutionTable) { resolutions ->
                addIn(resolutions.token, keys)
                addIsNull(resolutions.brandCartToken)
            }.list()
            if (resolutions.isEmpty()) {
                return@callPrimary
            }

            val brandCartTokenByCartItemToken: Map<Token<CART_ITEM>, Token<BRAND_CART>> =
                session.createYawnProjectedCriteria(DbCartItemTable) { cartItems ->
                    addIn(cartItems.token, resolutions.mapToSet { it.cartItemToken })

                    project(YawnProjections.pair(cartItems.token, cartItems.brandCartToken))
                }.list().toMap()

            val (resolvable, orphaned) = resolutions.partition { it.cartItemToken in brandCartTokenByCartItemToken }
            if (orphaned.isNotEmpty()) {
                logger.warn(
                    "Skipping resolutions whose cart item no longer exists",
                    CustomLogDetails.metadata("resolutionTokens" to orphaned.joinToString { it.token.id }),
                )
            }

            val brandCartTokens = resolvable.mapToSet { brandCartTokenByCartItemToken.getValue(it.cartItemToken) }
            if (config.dryRun) {
                logger.info(
                    "Dry run: would fill brand cart tokens and refresh removal flags",
                    CustomLogDetails.metadata("resolutionCount" to resolvable.size, "brandCartCount" to brandCartTokens.size),
                )
                return@callPrimary
            }

            for (resolution in resolvable) {
                resolution.brandCartToken = brandCartTokenByCartItemToken.getValue(resolution.cartItemToken)
                session.update(resolution)
            }
            autoResolutionRecordManager.refreshBrandCartAutoRemovedResolutionFlags(session, brandCartTokens)
        }
    }

    internal data class Parameters(
        val onlyActiveItemRemoved: Boolean = true,
        val cartItemTokensString: String = "",
    ) {
        val cartItemTokens: Set<Token<CART_ITEM>> = cartItemTokensString.splitToTokens()

        init {
            require(cartItemTokensString.isBlank() || cartItemTokens.isNotEmpty()) {
                "cartItemTokensString has no valid cart item tokens: $cartItemTokensString"
            }
        }
    }
}
