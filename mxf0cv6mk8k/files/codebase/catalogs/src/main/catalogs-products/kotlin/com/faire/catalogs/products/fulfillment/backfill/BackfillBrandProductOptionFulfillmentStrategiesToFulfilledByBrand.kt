package com.faire.catalogs.products.fulfillment.backfill

import app.cash.backfila.client.Description
import com.faire.backfila.client.BackfillConfig
import com.faire.backfila.client.MovedFrom
import com.faire.catalogs.persistence.fulfillment.entities.DbCatalogProductOptionFulfillmentStrategy
import com.faire.catalogs.persistence.fulfillment.entities.DbCatalogProductOptionFulfillmentStrategyTable
import com.faire.catalogs.products.fulfillment.service.FulfilledByFaireOffboardingOptionResetter
import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.core.common.NeverNotify
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.persistence.WriteSession
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.entity_backfill.YawnParameterizedBackfill
import com.faire.proto.products.fulfillment.ProductOptionFulfillmentStrategy
import com.faire.yawn.criteria.builder.EntityYawnQueryBuilder
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.FULFILLED_BY_FAIRE)

/**
 * Resets explicit product option fulfillment strategies to [ProductOptionFulfillmentStrategy.FULFILLED_BY_BRAND]
 * when a brand offboards from Fulfilled by Faire, and zeros on-hand inventory for each modified option.
 * Options on [ProductOptionFulfillmentStrategy.FULFILLED_BY_FAIRE_MULTI_LOCATION] keep their strategy and only have
 * their FAIRE location on-hand zeroed.
 *
 * Only updates options that already have a row in `product_option_fulfillment_strategy` with a non-brand strategy.
 * Options without a strategy row are left unchanged because the read path already treats them as fulfilled by brand.
 */
@MovedFrom("com.faire.catalogs.products.fulfillment.BackfillBrandProductOptionFulfillmentStrategiesToFulfilledByBrand")
@NeverNotify
@Singleton
@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class BackfillBrandProductOptionFulfillmentStrategiesToFulfilledByBrand @Inject constructor(
    private val offboardingOptionResetter: FulfilledByFaireOffboardingOptionResetter,
) : YawnParameterizedBackfill<
    DbCatalogProductOptionFulfillmentStrategy,
    BackfillBrandProductOptionFulfillmentStrategiesToFulfilledByBrand.Params,
    >() {

    override fun backfill(
        session: WriteSession,
        entity: DbCatalogProductOptionFulfillmentStrategy,
        config: BackfillConfig<Params>,
    ) {
        if (entity.fulfillmentStrategy == ProductOptionFulfillmentStrategy.FULFILLED_BY_BRAND) {
            return
        }

        if (config.dryRun) {
            logger.info(
                "Dry run: would reset product option for FbF off-boarding",
                mapOf(
                    "productOptionToken" to entity.productOptionToken,
                    "currentFulfillmentStrategy" to entity.fulfillmentStrategy,
                ),
            )
            return
        }

        val previousFulfillmentStrategy = entity.fulfillmentStrategy
        offboardingOptionResetter.reset(session, entity)

        logger.info(
            "Reset product option for FbF off-boarding",
            mapOf(
                "productOptionToken" to entity.productOptionToken,
                "previousFulfillmentStrategy" to previousFulfillmentStrategy,
            ),
        )
    }

    override fun loadEntity(
        session: WriteSession,
        entityClass: Class<DbCatalogProductOptionFulfillmentStrategy>,
        id: Id<DbCatalogProductOptionFulfillmentStrategy>,
    ): DbCatalogProductOptionFulfillmentStrategy {
        return session.createYawnCriteria(DbCatalogProductOptionFulfillmentStrategyTable) { strategy ->
            addEq(strategy.id, id)
        }.uniqueResult()
            ?: throw IllegalArgumentException("No fulfillment strategy found with id $id")
    }

    override fun criteria(
        session: ReadSession,
        config: BackfillConfig<Params>,
    ): EntityYawnQueryBuilder<DbCatalogProductOptionFulfillmentStrategy, *> {
        val brandTokens = config.parameters.brandTokens.split(DELIMITER)
            .asSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .map { it.toToken<BRAND>() }
            .toList()

        return offboardingOptionResetter.strategiesToResetCriteria(session, brandTokens)
    }

    data class Params(
        @Description("Comma-separated brand tokens to reset fulfillment strategies for")
        val brandTokens: String,
    )

    companion object {
        const val DELIMITER = ','
    }
}
