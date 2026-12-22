package com.faire.catalogs.false_oos.events

import com.faire.catalogs.client.events.BackInStockNotificationEvent
import com.faire.catalogs.false_oos.persistence.queries.BrandProductOptionExclusionKey
import com.faire.catalogs.false_oos.service.FalseOosExclusionService
import com.faire.catalogs.persistence.entities.DbCatalogProductOptionTable
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.event.BatchEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.proto.data.Product
import com.faire.yawn.project.YawnProjection
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val MAX_RESULTS_PER_QUERY = 10_000
private const val MAX_OPTIONS_PER_PRODUCT = 200
private const val MAX_OPTION_TOKENS_PER_CHUNK = 1_000
private const val MAX_PRODUCT_TOKENS_PER_CHUNK = (MAX_RESULTS_PER_QUERY - 1) / MAX_OPTIONS_PER_PRODUCT

/**
 * Clears the brand's false-OOS exclusion history for restocked product options. Re-checks the
 * option's current state on the primary before deleting so a delayed or product-level event can't
 * clear an exclusion for an option that's no longer in stock.
 */
@Singleton
@TagProductArea(ProductArea.PRODUCT_PURCHASABILITY)
internal class RestockEventListener @Inject internal constructor(
    private val transactor: Transactor,
    private val falseOosExclusionService: FalseOosExclusionService,
) : BatchEventConsumer<BackInStockNotificationEvent> {
    override fun consumeBatch(events: List<BackInStockNotificationEvent>) {
        if (events.isEmpty()) return

        val brandByOptionToken = events
            .filter { it.productOptionToken != null }
            .associate { it.productOptionToken!! to it.brandToken }
        val brandByProductToken = events
            .filter { it.productOptionToken == null }
            .associate { it.productToken to it.brandToken }
        if (brandByOptionToken.isEmpty() && brandByProductToken.isEmpty()) return

        // Primary (not replica): the event fires right after the option-state write and
        // replication lag can otherwise miss the row.
        val rows = transactor.callPrimaryReadOnly { session ->
            val rows = mutableListOf<OptionStateRow>()
            brandByOptionToken.keys.chunked(MAX_OPTION_TOKENS_PER_CHUNK).forEach { chunk ->
                rows += queryOptionStates(session, byOptionTokens = chunk)
            }
            brandByProductToken.keys.chunked(MAX_PRODUCT_TOKENS_PER_CHUNK).forEach { chunk ->
                rows += queryOptionStates(session, byProductTokens = chunk)
            }
            rows
        }

        val keys = rows
            .filter {
                it.state == Product.State.FOR_SALE && it.lifecycleState == Product.LifecycleState.PUBLISHED
            }
            .mapNotNull { row ->
                val brandToken = brandByOptionToken[row.token]
                    ?: brandByProductToken[row.productToken]
                    ?: return@mapNotNull null
                BrandProductOptionExclusionKey(brandToken, row.token)
            }

        if (keys.isEmpty()) return
        falseOosExclusionService.deleteExclusions(keys)
    }

    private fun queryOptionStates(
        session: ReadSession,
        byOptionTokens: Collection<Token<PRODUCT_OPTION>>? = null,
        byProductTokens: Collection<Token<PRODUCT>>? = null,
    ): List<OptionStateRow> {
        val rows = session.createYawnProjectedCriteria(DbCatalogProductOptionTable) { options ->
            if (byOptionTokens != null) addIn(options.token, byOptionTokens)
            if (byProductTokens != null) addIn(options.productToken, byProductTokens)
            project(
                RestockEventListener_OptionStateRowProjection.create(
                    productToken = options.productToken,
                    token = options.token,
                    state = options.states.state,
                    lifecycleState = options.states.lifecycleState,
                ),
            )
        }.maxResults(MAX_RESULTS_PER_QUERY).list()
        check(rows.size < MAX_RESULTS_PER_QUERY) {
            "RestockEventListener hit MAX_RESULTS_PER_QUERY=$MAX_RESULTS_PER_QUERY; shrink chunk sizes."
        }
        return rows
    }

    @YawnProjection
    internal data class OptionStateRow(
        val productToken: Token<PRODUCT>,
        val token: Token<PRODUCT_OPTION>,
        val state: Product.State,
        val lifecycleState: Product.LifecycleState,
    )
}
