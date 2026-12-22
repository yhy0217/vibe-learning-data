package com.faire.catalogs.products.backfill

import app.cash.backfila.client.Description
import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.catalogs.persistence.entities.DbCatalogProductCustomizationTable
import com.faire.catalogs.persistence.entities.DbCatalogProductTable
import com.faire.catalogs.products.backfill.RequiredCustomizationMinOrderQuantityResolver.ProductMinimums
import com.faire.catalogs.products.backfill.RequiredCustomizationMinOrderQuantityResolver.Resolution
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.applyIfNotEmpty
import com.faire.core.common.NotifyAfter
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.persistence.WriteSession
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.entity_backfill.YawnExposedEntityParametrizedBackfill
import com.faire.products.inventory.InventoryQuantity.Quantity
import com.faire.yawn.Yawn
import com.faire.yawn.criteria.builder.EntityYawnQueryBuilder
import com.faire.yawn.query.YawnSubQueryRestrictions
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.CUSTOMIZABLE_PRODUCTS)

@Singleton
@TagProductArea(ProductArea.CUSTOMIZABLE_PRODUCTS)
@NotifyAfter("2027-01-31")
internal class RequiredCustomizationMinOrderQuantityBackfill @Inject internal constructor() :
    YawnExposedEntityParametrizedBackfill<
        DbCatalogProduct,
        PRODUCT,
        RequiredCustomizationMinOrderQuantityBackfill.Parameters,
        >() {

    data class Parameters(
        @Description("Comma-separated brand tokens to limit the run to; empty covers every brand")
        val brandTokens: String = "",
        @Description("Comma-separated product tokens to limit the run to, for a pilot; empty covers every product")
        val productTokens: String = "",
    )

    override fun criteria(
        session: ReadSession,
        parameters: Parameters,
    ): EntityYawnQueryBuilder<DbCatalogProduct, *> {
        val productTokensWithActiveRequiredCustomizations = Yawn.createProjectedDetachedCriteria(
            DbCatalogProductCustomizationTable,
        ) { customizations ->
            addEq(customizations.active, true)
            addEq(customizations.required, true)
            project(customizations.productToken)
        }.distinct()
        return session.createYawnCriteria(DbCatalogProductTable) { products ->
            add(YawnSubQueryRestrictions.`in`(products.token, productTokensWithActiveRequiredCustomizations))
            applyIfNotEmpty(BackfillTokenParser.parse<BRAND>(parameters.brandTokens)) {
                addIn(products.brandToken, it)
            }
            applyIfNotEmpty(BackfillTokenParser.parse<PRODUCT>(parameters.productTokens)) {
                addIn(products.token, it)
            }
        }
    }

    override fun backfill(session: WriteSession, entity: DbCatalogProduct, dryRun: Boolean) = Unit

    override fun backfill(session: WriteSession, entity: DbCatalogProduct, dryRun: Boolean, parameters: Parameters) {
        val orderability = entity.orderability
        val requiredCustomizations = entity.getActiveCustomizations().filter { it.required }
        val resolution = RequiredCustomizationMinOrderQuantityResolver.resolve(
            ProductMinimums(
                productMinOrderQuantity = orderability.minOrderQuantity.quantity,
                perStyleMinOrderQuantity = orderability.perStyleMinOrderQuantity.quantity,
                unitMultiplier = orderability.unitMultiplier,
                requiredCustomizationMinOrderQuantities = requiredCustomizations.map { it.minOrderQuantity.quantity },
            ),
        )
        val target = when (resolution) {
            is Resolution.AlreadyConsistent -> return
            is Resolution.NotMultipleOfCaseSize -> {
                logger.warn(
                    "Skipping product whose minimum order quantity is not a multiple of its case size",
                    CustomLogDetails.metadata(
                        "productToken" to entity.token.id,
                        "brandToken" to entity.brandToken.id,
                        "unitMultiplier" to orderability.unitMultiplier,
                        "productMinOrderQuantity" to orderability.minOrderQuantity.quantity,
                        "dryRun" to dryRun,
                    ),
                )
                return
            }
            is Resolution.Reconcile -> resolution.targetMinOrderQuantity
        }
        logger.info(
            "Reconciling required customization minimum order quantities",
            CustomLogDetails.metadata(
                "productToken" to entity.token.id,
                "brandToken" to entity.brandToken.id,
                "productMinOrderQuantity" to orderability.minOrderQuantity.quantity,
                "perStyleMinOrderQuantity" to orderability.perStyleMinOrderQuantity.quantity,
                "requiredCustomizationMinOrderQuantitiesBefore" to requiredCustomizations.associate {
                    it.token.id to it.minOrderQuantity.quantity
                },
                "requiredCustomizationMinOrderQuantityAfter" to target,
                "dryRun" to dryRun,
            ),
        )
        if (dryRun) return

        for (customization in requiredCustomizations.filter { it.minOrderQuantity.quantity != target }) {
            customization.minOrderQuantity = Quantity.get(target)
            session.update(customization)
        }
        session.update(entity)
    }
}
