package com.faire.catalogs.products.backfill

import app.cash.backfila.client.Description
import com.faire.catalogs.persistence.entities.DbCatalogProductCustomization
import com.faire.catalogs.persistence.entities.DbCatalogProductCustomizationTable
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_CUSTOMIZATION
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
import com.faire.yawn.criteria.builder.EntityYawnQueryBuilder
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.CUSTOMIZABLE_PRODUCTS)

@Singleton
@TagProductArea(ProductArea.CUSTOMIZABLE_PRODUCTS)
@NotifyAfter("2027-01-31")
internal class ClearInstructionsRepeatingFieldNameBackfill @Inject internal constructor(
    private val customizationAuthoringLocaleResolver: CustomizationAuthoringLocaleResolver,
) : YawnExposedEntityParametrizedBackfill<
    DbCatalogProductCustomization,
    PRODUCT_CUSTOMIZATION,
    ClearInstructionsRepeatingFieldNameBackfill.Parameters,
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
    ): EntityYawnQueryBuilder<DbCatalogProductCustomization, *> =
        session.createYawnCriteria(DbCatalogProductCustomizationTable) { customizations ->
            addIsNotNull(customizations.fieldName)
            addNotEq(customizations.instructions, "")
            applyIfNotEmpty(BackfillTokenParser.parse<BRAND>(parameters.brandTokens)) {
                addIn(customizations.brandToken, it)
            }
            applyIfNotEmpty(BackfillTokenParser.parse<PRODUCT>(parameters.productTokens)) {
                addIn(customizations.productToken, it)
            }
        }

    override fun backfill(session: WriteSession, entity: DbCatalogProductCustomization, dryRun: Boolean) {
        val fieldName = entity.fieldName
        if (!InstructionsRepeatingFieldNameMatcher.repeatsFieldName(entity.instructions, fieldName)) return
        val localeKey = customizationAuthoringLocaleResolver.resolve(
            customizationToken = entity.token,
            brandToken = entity.brandToken,
            originalLocaleKey = entity.getOriginalLocaleKey(),
        )
        logger.info(
            "Clearing customization instructions that repeat the field name",
            CustomLogDetails.metadata(
                "productToken" to entity.productToken.id,
                "customizationToken" to entity.token.id,
                "active" to entity.active,
                "exactMatch" to (entity.instructions == fieldName),
                "localeKey" to localeKey.toString(),
                "dryRun" to dryRun,
            ),
        )
        if (dryRun) return
        entity.setInstructions(session, "", localeKey)
        session.update(entity)
    }
}
