package com.faire.catalogs.localization.backfill

import app.cash.backfila.client.Description
import com.faire.backfila.client.BackfillConfig
import com.faire.catalogs.localization.backfill.CatalogsConvertEntityLocalizableIdToTokenBackfill.Parameters
import com.faire.catalogs.persistence.translations.entities.DbCatalogTranslation
import com.faire.catalogs.persistence.translations.entities.DbCatalogTranslationTable
import com.faire.catalogs.persistence.translations.entities.DbCatalogsMigratingExposedLocalizableEntity
import com.faire.catalogs.persistence.translations.queries.CatalogTranslationQueries
import com.faire.core.common.NeverNotify
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.ReadSession
import com.faire.persistence.WriteSession
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.entity_backfill.YawnParameterizedBackfill
import com.faire.translator.client.human_translations.LocalizableEntityClassByTableNameProvider
import com.faire.yawn.criteria.builder.EntityYawnQueryBuilder
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.TRANSLATIONS)

/**
 * This backfill converts a localizable entity identifier from ID to token on DbCatalogTranslation,
 * where the referenced localizable entity implements [DbCatalogsMigratingExposedLocalizableEntity].
 */
@TagProductArea(ProductArea.TRANSLATIONS)
@NeverNotify
@Singleton
internal class CatalogsConvertEntityLocalizableIdToTokenBackfill @Inject constructor(
    private val localizableEntityClassByTableNameProvider: LocalizableEntityClassByTableNameProvider,
) : YawnParameterizedBackfill<DbCatalogTranslation, Parameters>() {

    override fun criteria(
        session: ReadSession,
        config: BackfillConfig<Parameters>,
    ): EntityYawnQueryBuilder<DbCatalogTranslation, *> {
        return session.createYawnCriteria(DbCatalogTranslationTable) { translations ->
            val entityMappings = join(translations.entityMapping)
            addEq(entityMappings.entityTableName, config.parameters.tableName)
            addIsNotNull(translations.localizableEntityId)
        }
    }

    override fun backfill(session: WriteSession, entity: DbCatalogTranslation, config: BackfillConfig<Parameters>) {
        val tableName = entity.localizableEntityTableName
        val entityClass = localizableEntityClassByTableNameProvider.getEntityClassByTableName(tableName)
            ?: error("Cannot find entity class from table name $tableName")

        val localizableEntityId = entity.localizableEntityId!!
        val dbEntity = session.get(entityClass, localizableEntityId)

        if (dbEntity == null) {
            logger.info("Cannot find localizable entity $localizableEntityId on table $tableName")
            return
        }

        // TODO (FD-241002): Validate that entity implements DbCatalogsMigratingExposedLocalizableEntity instead
        // when PR is merged.
        val localizableEntityToken = (dbEntity as? DbExposedEntity<*>)?.token
            ?: throw IllegalArgumentException("Entity ${dbEntity::class.java.name} is not an exposed entity.")

        if (config.dryRun) {
            logger.info(
                message = "Switching localizable entity identifier",
                metadata = mapOf(
                    "entityId" to entity.id.id,
                    "localizableEntityID" to localizableEntityId.id,
                    "entityToken" to localizableEntityToken,
                ),
            )
            return
        }

        CatalogTranslationQueries.setLocalizableEntityIdentifier(
            session = session,
            localizableEntityId = null,
            localizableEntityToken = localizableEntityToken,
            id = entity.id,
        )
    }

    /**
     * Parameters for backfill.
     */
    data class Parameters(
        @Description("DB table name in snake case")
        val tableName: String,
    )
}
