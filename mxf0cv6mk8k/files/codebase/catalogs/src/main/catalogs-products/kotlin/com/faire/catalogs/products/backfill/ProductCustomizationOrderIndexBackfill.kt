package com.faire.catalogs.products.backfill

import app.cash.backfila.client.Description
import com.faire.backfila.client.BaseBackfillConfig
import com.faire.backfila.client.CreateBackfillConfig
import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.catalogs.persistence.entities.DbCatalogProductTable
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_CUSTOMIZATION
import com.faire.core.common.NotifyAfter
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.persistence.WriteSession
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.entity_backfill.YawnExposedEntityParametrizedBackfill
import com.faire.yawn.criteria.builder.EntityYawnQueryBuilder
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.CUSTOMIZABLE_PRODUCTS)

@Singleton
@TagProductArea(ProductArea.CUSTOMIZABLE_PRODUCTS)
@NotifyAfter("2027-01-31")
internal class ProductCustomizationOrderIndexBackfill @Inject internal constructor() :
    YawnExposedEntityParametrizedBackfill<
        DbCatalogProduct,
        PRODUCT,
        ProductCustomizationOrderIndexBackfill.Parameters,
        >() {

    data class Parameters(
        @Description("Comma-separated product tokens to reorder")
        val productTokens: String = "",
        @Description(
            "Comma-separated customizationToken:orderIndex pairs covering every customization of each listed " +
                "product, inactive ones included",
        )
        val customizationOrderIndexes: String = "",
    ) {
        val parsedProductTokens: List<Token<PRODUCT>> by lazy {
            CustomizationBackfillParameterParser.parseTokens(productTokens)
        }

        val orderIndexByToken: Map<Token<PRODUCT_CUSTOMIZATION>, Long> by lazy {
            CustomizationBackfillParameterParser.parseCountsByToken(customizationOrderIndexes)
        }
    }

    override fun validate(config: BaseBackfillConfig<Parameters>): CreateBackfillConfig {
        require(config.parameters.parsedProductTokens.isNotEmpty()) { "productTokens must list at least one product" }
        require(config.parameters.orderIndexByToken.isNotEmpty()) {
            "customizationOrderIndexes must list at least one customization"
        }
        logger.info(
            "Reordering product customizations from the requested order indexes",
            CustomLogDetails.metadata(
                "productTokenCount" to config.parameters.parsedProductTokens.size,
                "customizationOrderIndexCount" to config.parameters.orderIndexByToken.size,
                "dryRun" to config.dryRun,
            ),
        )
        return super.validate(config)
    }

    override fun criteria(
        session: ReadSession,
        parameters: Parameters,
    ): EntityYawnQueryBuilder<DbCatalogProduct, *> = session.createYawnCriteria(DbCatalogProductTable) { products ->
        addIn(products.token, parameters.parsedProductTokens)
    }

    override fun backfill(session: WriteSession, entity: DbCatalogProduct, dryRun: Boolean) = Unit

    override fun backfill(session: WriteSession, entity: DbCatalogProduct, dryRun: Boolean, parameters: Parameters) {
        val customizations = entity.getCustomizationsIncludingInactive()
        val missingTokens = customizations.map { it.token }.filterNot { it in parameters.orderIndexByToken }
        val skipReason = when {
            missingTokens.isNotEmpty() -> SkipReason.MISSING_FROM_REQUESTED_ORDER
            customizations.distinctBy { parameters.orderIndexByToken.getValue(it.token) }.size < customizations.size ->
                SkipReason.DUPLICATE_REQUESTED_INDEXES
            customizations.distinctBy { it.orderIndex }.size == customizations.size -> SkipReason.NO_TIED_ORDER_INDEX
            else -> null
        }
        if (skipReason != null) {
            logger.info(
                "Skipping product customization reorder",
                CustomLogDetails.metadata(
                    "productToken" to entity.token.id,
                    "reason" to skipReason.name,
                    "missingCustomizationTokens" to missingTokens.map { it.id },
                    "dryRun" to dryRun,
                ),
            )
            return
        }
        val orderIndexesBefore = customizations.associate { it.token to it.orderIndex }
        val customizationsInRequestedOrder = customizations.sortedBy { parameters.orderIndexByToken.getValue(it.token) }
        logger.info(
            "Reordering product customizations",
            CustomLogDetails.metadata(
                "productToken" to entity.token.id,
                "customizationTokens" to customizationsInRequestedOrder.map { it.token.id },
                "dryRun" to dryRun,
            ),
        )
        if (dryRun) return
        entity.reorderCustomizations(customizationsInRequestedOrder)
        for (customization in customizationsInRequestedOrder) {
            if (customization.orderIndex != orderIndexesBefore.getValue(customization.token)) {
                session.update(customization)
            }
        }
    }

    private enum class SkipReason {
        MISSING_FROM_REQUESTED_ORDER,
        DUPLICATE_REQUESTED_INDEXES,
        NO_TIED_ORDER_INDEX,
    }
}
