package com.faire.catalogs.products.backfill

import app.cash.backfila.client.Description
import com.faire.backfila.client.BaseBackfillConfig
import com.faire.backfila.client.CreateBackfillConfig
import com.faire.catalogs.persistence.entities.DbCatalogProductCustomization
import com.faire.catalogs.persistence.entities.DbCatalogProductCustomizationTable
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_CUSTOMIZATION
import com.faire.common.mapToSet
import com.faire.core.common.NotifyAfter
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.entity_backfill.YawnExposedEntityParametrizedBackfill
import com.faire.proto.data.ProductCustomizationTypeEnum.CustomizationType
import com.faire.yawn.criteria.builder.EntityYawnQueryBuilder
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.CUSTOMIZABLE_PRODUCTS)

private const val RENAMING_MESSAGE = "Renaming customization field as if unnamed"
private const val SKIPPED_MESSAGE = "Skipping customization field rename"

@Singleton
@TagProductArea(ProductArea.CUSTOMIZABLE_PRODUCTS)
@NotifyAfter("2027-01-31")
internal class RenameProductCustomizationFieldsAsUnnamedBackfill @Inject internal constructor(
    private val transactor: Transactor,
    private val unnamedTextCustomizationFieldNamer: UnnamedTextCustomizationFieldNamer,
) : YawnExposedEntityParametrizedBackfill<
    DbCatalogProductCustomization,
    PRODUCT_CUSTOMIZATION,
    RenameProductCustomizationFieldsAsUnnamedBackfill.Parameters,
    >() {

    data class Parameters(
        @Description("Comma-separated TEXT product customization tokens to rename as if their field name were empty")
        val customizationTokens: String = "",
    ) {
        val tokensToRename: Set<Token<PRODUCT_CUSTOMIZATION>> by lazy {
            BackfillTokenParser.parse<PRODUCT_CUSTOMIZATION>(customizationTokens).toSet()
        }
    }

    override fun validate(config: BaseBackfillConfig<Parameters>): CreateBackfillConfig {
        val requested = config.parameters.tokensToRename
        require(requested.isNotEmpty()) { "customizationTokens must list at least one customization token" }
        val existing = transactor.callPrimaryReadOnly { session ->
            session.createYawnCriteria(DbCatalogProductCustomizationTable) { customizations ->
                addIn(customizations.token, requested)
            }.list().mapToSet { it.token }
        }
        for (missing in requested - existing) {
            logSkipped(missing, reason = SkipReason.NOT_FOUND, dryRun = config.dryRun)
        }
        return super.validate(config)
    }

    override fun criteria(
        session: ReadSession,
        parameters: Parameters,
    ): EntityYawnQueryBuilder<DbCatalogProductCustomization, *> =
        session.createYawnCriteria(DbCatalogProductCustomizationTable) { customizations ->
            addIn(customizations.token, parameters.tokensToRename)
        }

    override fun backfill(session: WriteSession, entity: DbCatalogProductCustomization, dryRun: Boolean) {
        if (entity.type != CustomizationType.TEXT) {
            logSkipped(entity.token, reason = SkipReason.NOT_TEXT, dryRun = dryRun)
            return
        }
        val naming = unnamedTextCustomizationFieldNamer.resolveNaming(session, entity)
        val oldFieldName = entity.fieldName
        if (naming.fieldName == oldFieldName && !naming.fromInstructions) {
            logSkipped(entity.token, reason = SkipReason.UNCHANGED, dryRun = dryRun)
            return
        }
        logger.info(
            RENAMING_MESSAGE,
            CustomLogDetails.metadata(
                "customizationToken" to entity.token.id,
                "productToken" to entity.productToken.id,
                "oldFieldName" to oldFieldName.orEmpty(),
                "newFieldName" to naming.fieldName,
                "rule" to if (naming.fromInstructions) "FROM_INSTRUCTIONS" else "DEFAULT_FIELD_NAME",
                "localeKey" to naming.localeKey.toString(),
                "dryRun" to dryRun,
            ),
        )
        if (dryRun) return
        unnamedTextCustomizationFieldNamer.applyNaming(session, entity, naming)
        session.update(entity)
    }

    private fun logSkipped(customizationToken: Token<PRODUCT_CUSTOMIZATION>, reason: SkipReason, dryRun: Boolean) {
        logger.info(
            SKIPPED_MESSAGE,
            CustomLogDetails.metadata(
                "customizationToken" to customizationToken.id,
                "reason" to reason.name,
                "dryRun" to dryRun,
            ),
        )
    }

    private enum class SkipReason {
        NOT_FOUND,
        NOT_TEXT,
        UNCHANGED,
    }
}
