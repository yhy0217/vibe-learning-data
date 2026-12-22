package com.faire.catalogs.inventory.backfill

import app.cash.backfila.client.Description
import com.faire.backfila.client.BackfillConfig
import com.faire.backfila.client.MovedFrom
import com.faire.catalogs.inventory.service.CatalogEventSubscriptionsMetricsService
import com.faire.catalogs.persistence.entities.DbCatalogProductOptionTable
import com.faire.catalogs.persistence.replicated.entities.DbCatalogEventSubscription
import com.faire.catalogs.persistence.replicated.entities.DbCatalogEventSubscriptionTable
import com.faire.catalogs.products.BRAND_INVENTORY_LIFECYCLE_STATES
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.applyIfNotEmpty
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.core.common.NeverNotify
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.persistence.entity_backfill.YawnParameterizedBackfill
import com.faire.proto.data.EventSubscriptionType
import com.faire.proto.data.Product
import com.faire.yawn.criteria.builder.EntityYawnQueryBuilder
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.PRODUCT_PURCHASABILITY)

@MovedFrom("com.faire.catalogs.inventory.CatalogEventSubscriptionsMetricsBackfill")
@NeverNotify
@Singleton
@TagProductArea(ProductArea.PRODUCT_PURCHASABILITY)
internal class CatalogEventSubscriptionsMetricsBackfill @Inject internal constructor(
    private val transactor: Transactor,
    private val catalogEventSubscriptionsMetricsService: CatalogEventSubscriptionsMetricsService,
) : YawnParameterizedBackfill<DbCatalogEventSubscription, CatalogEventSubscriptionsMetricsBackfill.Params>() {

    data class Params(
        @Description(
            "Comma-separated list of brand_tokens to backfill; default is all brands. " +
                "Do not use this parameter along with productOptionTokens",
        )
        val brandTokens: String,

        @Description(
            "Comma-separated list of product_option_tokens to backfill; default is all product options" +
                "Do not use this parameter along with brandTokens",
        )
        val productOptionTokens: String,
    )

    override fun criteria(
        session: ReadSession,
        config: BackfillConfig<Params>,
    ): EntityYawnQueryBuilder<DbCatalogEventSubscription, *> {
        return session.createYawnCriteria(DbCatalogEventSubscriptionTable) { eventSubscription ->
            addIsNull(eventSubscription.completedAt)
            addEq(eventSubscription.deletedByRecipient, false)
            addEq(eventSubscription.eventType, EventSubscriptionType.BACK_IN_STOCK)
        }
    }

    override fun runBatch(
        keys: List<Id<DbCatalogEventSubscription>>,
        config: BackfillConfig<Params>,
    ) {
        val brandTokensToBackfill = config.parameters.brandTokens.split(DELIMITER)
            .asSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .map { it.toToken<TokenType.BRAND>() }
            .toList()

        val optionTokensToBackfill = config.parameters.productOptionTokens.split(DELIMITER)
            .asSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .map { it.toToken<TokenType.PRODUCT_OPTION>() }
            .toList()

        transactor.callPrimary { session ->
            val optionTokensInBatch =
                session.createYawnProjectedCriteria(DbCatalogEventSubscriptionTable) { eventSubscription ->
                    addIn(eventSubscription.id, keys)
                    project(eventSubscription.watchedToken)
                }.distinct().set().mapToSet { it as Token<TokenType.PRODUCT_OPTION> }

            val watchedProductOptionTokens =
                session.createYawnProjectedCriteria(DbCatalogProductOptionTable) { productOption ->
                    applyIfNotEmpty(optionTokensToBackfill) {
                        addIn(productOption.token, optionTokensToBackfill)
                    }
                    applyIfNotEmpty(brandTokensToBackfill) {
                        addIn(productOption.brandToken, brandTokensToBackfill)
                    }
                    addIn(productOption.token, optionTokensInBatch)
                    addEq(productOption.brandAvailability, Product.BrandAvailability.OUT_OF_STOCK)
                    addIn(productOption.states.lifecycleState, Product.LifecycleState.BRAND_INVENTORY_LIFECYCLE_STATES)
                    project(productOption.token)
                }.set()

            for (productOptionToken in watchedProductOptionTokens) {
                val eventSubscriptionsMetrics =
                    catalogEventSubscriptionsMetricsService.calculateMetricsForProductOption(
                        productOptionToken = productOptionToken,
                        session = session,
                    )

                if (eventSubscriptionsMetrics == null) {
                    logger.info("skipping backfill since $productOptionToken is not in inventory")
                    continue
                }

                if (config.dryRun) {
                    logger.info(
                        "Dry run: computed ${eventSubscriptionsMetrics.backInStockSubscriptionsCount}" +
                            " for product option $productOptionToken",
                    )
                } else {
                    logger.info(
                        "Wet run: computed ${eventSubscriptionsMetrics.backInStockSubscriptionsCount}" +
                            " for product option $productOptionToken",
                    )
                    catalogEventSubscriptionsMetricsService.saveEventSubscriptionsMetrics(
                        catalogEventSubscriptionsMetrics = eventSubscriptionsMetrics,
                        session = session,
                    )
                    logger.info(
                        "Wet run: saved ${eventSubscriptionsMetrics.backInStockSubscriptionsCount}" +
                            " for product option $productOptionToken",
                    )
                }
            }
        }
    }

    companion object {
        const val DELIMITER = ','
    }
}
