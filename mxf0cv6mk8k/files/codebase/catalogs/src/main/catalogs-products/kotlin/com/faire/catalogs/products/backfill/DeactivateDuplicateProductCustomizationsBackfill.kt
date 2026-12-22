package com.faire.catalogs.products.backfill

import app.cash.backfila.client.Description
import com.faire.backfila.client.BaseBackfillConfig
import com.faire.backfila.client.CreateBackfillConfig
import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.catalogs.persistence.entities.DbCatalogProductCustomization
import com.faire.catalogs.persistence.entities.DbCatalogProductCustomizationTable
import com.faire.catalogs.persistence.entities.DbCatalogProductTable
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_CUSTOMIZATION
import com.faire.common.applyIfNotEmpty
import com.faire.common.mapToSet
import com.faire.core.common.NotifyAfter
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.persistence.WriteSession
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.entity_backfill.YawnExposedEntityParametrizedBackfill
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.ProductCustomizationTypeEnum.CustomizationType
import com.faire.proto.geo.GeoConstraint
import com.faire.yawn.Yawn
import com.faire.yawn.criteria.builder.EntityYawnQueryBuilder
import com.faire.yawn.query.YawnSubQueryRestrictions
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime
import org.joda.time.DateTimeZone

private val logger = Logger.getLogger(ProductArea.CUSTOMIZABLE_PRODUCTS)

private val LEGACY_CUSTOMIZATIONS_CREATED_BEFORE = DateTime(2024, 1, 1, 0, 0, DateTimeZone.UTC)

@Singleton
@TagProductArea(ProductArea.CUSTOMIZABLE_PRODUCTS)
@NotifyAfter("2027-01-31")
internal class DeactivateDuplicateProductCustomizationsBackfill @Inject internal constructor() :
    YawnExposedEntityParametrizedBackfill<
        DbCatalogProduct,
        PRODUCT,
        DeactivateDuplicateProductCustomizationsBackfill.Parameters,
        >() {

    data class Parameters(
        @Description("Comma-separated brand tokens to limit the run to; empty covers every brand")
        val brandTokens: String = "",
        @Description("Comma-separated product tokens to limit the run to, for a pilot; empty covers every product")
        val productTokens: String = "",
        @Description(
            "Comma-separated customizationToken:count pairs giving how many open cart items answered each copy; " +
                "regenerate right before running. Unlisted copies count as 0",
        )
        val openCartAnswerCounts: String = "",
    ) {
        val openCartAnswerCountsByToken: Map<Token<PRODUCT_CUSTOMIZATION>, Long> by lazy {
            CustomizationBackfillParameterParser.parseCountsByToken(openCartAnswerCounts)
        }
    }

    override fun validate(config: BaseBackfillConfig<Parameters>): CreateBackfillConfig {
        logger.info(
            "Ranking duplicate customizations by open cart answers",
            CustomLogDetails.metadata(
                "openCartAnswerCountEntries" to config.parameters.openCartAnswerCountsByToken.size,
                "dryRun" to config.dryRun,
            ),
        )
        return super.validate(config)
    }

    override fun criteria(
        session: ReadSession,
        parameters: Parameters,
    ): EntityYawnQueryBuilder<DbCatalogProduct, *> {
        val productTokensWithLegacyTextCustomizations = Yawn.createProjectedDetachedCriteria(
            DbCatalogProductCustomizationTable,
        ) { customizations ->
            addEq(customizations.type, CustomizationType.TEXT)
            addEq(customizations.active, true)
            addLt(customizations.createdAt, LEGACY_CUSTOMIZATIONS_CREATED_BEFORE)
            project(customizations.productToken)
        }.distinct()
        return session.createYawnCriteria(DbCatalogProductTable) { products ->
            add(YawnSubQueryRestrictions.`in`(products.token, productTokensWithLegacyTextCustomizations))
            applyIfNotEmpty(CustomizationBackfillParameterParser.parseTokens<BRAND>(parameters.brandTokens)) {
                addIn(products.brandToken, it)
            }
            applyIfNotEmpty(CustomizationBackfillParameterParser.parseTokens<PRODUCT>(parameters.productTokens)) {
                addIn(products.token, it)
            }
        }
    }

    override fun backfill(session: WriteSession, entity: DbCatalogProduct, dryRun: Boolean) = Unit

    override fun backfill(session: WriteSession, entity: DbCatalogProduct, dryRun: Boolean, parameters: Parameters) {
        val copies = entity.getActiveCustomizations()
        val isLegacyProductWithCopies = copies.size > 1 && copies.all {
            it.type == CustomizationType.TEXT && it.createdAt.isBefore(LEGACY_CUSTOMIZATIONS_CREATED_BEFORE)
        }
        if (!isLegacyProductWithCopies) return
        val distinctSettings = copies.mapToSet { copy ->
            CustomizationSettings(
                instructions = copy.instructions.trim(),
                fieldName = copy.fieldName?.trim(),
                required = copy.required,
                minOrderQuantity = copy.minOrderQuantity.quantity,
                retailerInputMaxChars = copy.retailerInputMaxChars,
                additionalCharges = copy.additionalChargeAmounts.mapToSet { it.geoConstraint to it.chargeAmount },
            )
        }
        if (distinctSettings.size > 1) {
            logger.info(
                "Skipping product with differing duplicate customizations",
                CustomLogDetails.metadata(
                    "productToken" to entity.token.id,
                    "customizationTokens" to copies.map { it.token.id },
                    "dryRun" to dryRun,
                ),
            )
            return
        }
        val openCartAnswers = { copy: DbCatalogProductCustomization ->
            parameters.openCartAnswerCountsByToken[copy.token] ?: 0L
        }
        val kept = copies.minWith(
            compareByDescending(openCartAnswers)
                .thenBy { it.createdAt }
                .thenBy { it.orderIndex },
        )
        val duplicates = copies - kept
        logger.info(
            "Deactivating duplicate customizations",
            CustomLogDetails.metadata(
                "productToken" to entity.token.id,
                "keptCustomizationToken" to kept.token.id,
                "deactivatedCustomizationTokens" to duplicates.map { it.token.id },
                "openCartAnswers" to openCartAnswers(kept),
                "dryRun" to dryRun,
            ),
        )
        if (dryRun) return
        for (duplicate in duplicates) {
            duplicate.active = false
            session.update(duplicate)
        }
    }

    private data class CustomizationSettings(
        val instructions: String,
        val fieldName: String?,
        val required: Boolean,
        val minOrderQuantity: Long,
        val retailerInputMaxChars: Long,
        val additionalCharges: Set<Pair<GeoConstraint, FaireMoney>>,
    )
}
