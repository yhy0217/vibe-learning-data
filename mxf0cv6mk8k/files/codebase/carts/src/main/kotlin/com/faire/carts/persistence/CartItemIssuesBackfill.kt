package com.faire.carts.persistence

import com.faire.backfila.client.Backfill
import com.faire.backfila.client.BackfillConfig
import com.faire.backfila.client.PartitionProvider
import com.faire.backfila.client.UnshardedPartitionProvider
import com.faire.carts.issues.RecalculateCartItemIssuesEvent
import com.faire.common.Token
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.CART_ITEM
import com.faire.core.common.NeverNotify
import com.faire.core.event.EventPublisher
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.localization.LocaleKey
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.TypedCriteria
import com.faire.persistence.asTypedCriteria
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.yawn.project.YawnProjection
import jakarta.inject.Inject
import org.joda.time.DateTime

private val logger = Logger.getLogger(ProductArea.CART)

@TagProductArea(ProductArea.CART)
@NeverNotify
internal class CartItemIssuesBackfill @Inject constructor(
    private val transactor: Transactor,
    private val eventPublisher: EventPublisher,
    private val clock: Clock,
) : Backfill<DbCartItem, Token<CART_ITEM>, CartItemIssuesBackfill.Parameters>() {
    override fun primaryKeyHibernateName(): String {
        return "token"
    }

    override fun primaryKeyName(): String {
        return "token"
    }

    override fun partitionProvider(): PartitionProvider {
        return UnshardedPartitionProvider(transactor)
    }

    override fun backfillCriteria(
        session: ReadSession,
        config: BackfillConfig<Parameters>,
    ): TypedCriteria<DbCartItem> {
        return session.createYawnCriteria(DbCartItemTable) { cartItems ->
            val carts = join(cartItems.cart)
            addEq(carts.active, true)
            if (config.parameters.cartTokens.isNotEmpty()) {
                addIn(cartItems.cartToken, config.parameters.cartTokens)
            }
            if (config.parameters.cartItemTokens.isNotEmpty()) {
                addIn(cartItems.token, config.parameters.cartItemTokens)
            }
        }.asTypedCriteria()
    }

    override fun runBatch(keys: List<Token<CART_ITEM>>, config: BackfillConfig<Parameters>) {
        val recalculateCartItemIssuesData = transactor.callPrimaryReadOnly { session ->
            session.createYawnProjectedCriteria(DbCartItemTable) { cartItems ->
                val carts = join(cartItems.cart)
                val retailers = join(carts.retailer)
                val ownerUsers = join(retailers.ownerUser)

                addIn(cartItems.token, keys)

                project(
                    CartItemIssuesBackfill_RecalculateCartItemIssuesDataProjection.create(
                        cartItemToken = cartItems.token,
                        cartToken = cartItems.cartToken,
                        cartItemVersion = cartItems.version,
                        localeKey = ownerUsers.localeKey,
                        localeVersion = ownerUsers.version,
                    ),
                )
            }.list()
        }

        val events = recalculateCartItemIssuesData.map { it.toEvent(clock.currentDateTime()) }

        if (!config.dryRun) {
            eventPublisher.publishBatch(events, clock.currentDateTime())
        } else {
            logger.info("Refreshing issues for cart items ${keys.joinToString()}.")
        }
    }

    @YawnProjection
    internal data class RecalculateCartItemIssuesData(
        val cartItemToken: Token<CART_ITEM>,
        val cartToken: Token<CART>,
        val cartItemVersion: Long,
        val localeKey: LocaleKey?,
        val localeVersion: Long,
    ) {
        fun toEvent(now: DateTime): RecalculateCartItemIssuesEvent {
            return RecalculateCartItemIssuesEvent(
                cartItemToken = cartItemToken,
                cartToken = cartToken,
                triggeringEntityToken = cartItemToken,
                triggeringEntityVersion = cartItemVersion,
                localeKey = localeKey ?: LocaleKey.ENGLISH,
                localeSourceVersion = localeVersion,
                retryCount = 0,
                originalCreationTime = now,
            )
        }
    }

    internal data class Parameters(
        val cartTokensString: String = "",
        val cartItemTokensString: String = "",
    ) {
        val cartTokens: Set<Token<CART>> = cartTokensString.splitToTokens()
        val cartItemTokens: Set<Token<CART_ITEM>> = cartItemTokensString.splitToTokens()
    }
}
