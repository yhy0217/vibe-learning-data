package com.faire.catalogs.localization.backfill

import app.cash.backfila.client.Description
import com.faire.backfila.client.BackfillConfig
import com.faire.backfila.client.BaseBackfillConfig
import com.faire.backfila.client.CreateBackfillConfig
import com.faire.catalogs.localization.backfill.OverrideCatalogTranslationBackfill.Parameters
import com.faire.catalogs.localization.service.CatalogTranslationOverrideSourceValidator
import com.faire.catalogs.persistence.translations.entities.DbCatalogLocalizableEntity
import com.faire.catalogs.persistence.translations.entities.DbCatalogTranslation
import com.faire.catalogs.persistence.translations.entities.DbCatalogTranslationTable
import com.faire.catalogs.persistence.translations.queries.CatalogTranslationQueries
import com.faire.common.mapNotNullToSet
import com.faire.core.common.NeverNotify
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.LocaleKey
import com.faire.localization.TranslationSource
import com.faire.persistence.ReadSession
import com.faire.persistence.WriteSession
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.entity_backfill.YawnParameterizedBackfill
import com.faire.reflect.reflections.addFairePackageUrls
import com.faire.reflect.reflections.filterFaireClasses
import com.faire.translator.client.jobs.BumpEntityVersionJob
import com.faire.translator.client.util.FieldIdentifier
import com.faire.yawn.criteria.builder.EntityYawnQueryBuilder
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.reflections.Reflections
import org.reflections.scanners.SubTypesScanner
import org.reflections.util.ConfigurationBuilder
import javax.persistence.Table
import kotlin.reflect.full.findAnnotation

private val logger = Logger.getLogger(ProductArea.TRANSLATIONS)

/**
 * All valid table names from classes that implement DbCatalogLocalizableEntity.
 * Computed once at class loading time using reflection.
 */
private val VALID_TABLE_NAMES: Set<String> by lazy {
    val reflections = Reflections(
        ConfigurationBuilder()
            .setScanners(SubTypesScanner())
            .filterFaireClasses()
            .addFairePackageUrls(),
    )

    reflections.getSubTypesOf(DbCatalogLocalizableEntity::class.java)
        .asSequence()
        .map { it.kotlin }
        .filterNot { it.isAbstract }
        .mapNotNullToSet { klass ->
            klass.findAnnotation<Table>()?.name
        }
}

/**
 * Backfill to override a machine-generated translation with admin-provided text.
 *
 * This backfill allows administrators to override machine translations for any translated entity
 * (products, brands, variations, etc.) with custom text. Key features:
 * - Works with entity IDs (not tokens) since not all entities have tokens
 * - Can only override machine-generated translations (validates source is not USER)
 * - Updates source to OVERRIDE to prevent machine retranslation
 * - One translation per execution for maximum audit granularity
 * - Full audit trail: creator, approver, timestamp tracked by Backfila
 *
 * Parameters:
 * - tableName: DB table name in snake case (e.g., "products")
 * - columnName: DB column name in snake case (e.g., "name")
 * - entityId: The entity ID (not token) to override translation for
 * - locale: Locale key (e.g., "de_DE", "fr_FR")
 * - translationText: The override text to set
 *
 * Example usage:
 * - tableName: "products"
 * - columnName: "name"
 * - entityId: "123456"
 * - locale: "de_DE"
 * - translationText: "Handgefertigte Ledertasche"
 */
@TagProductArea(ProductArea.TRANSLATIONS)
@NeverNotify
@Singleton
internal class OverrideCatalogTranslationBackfill @Inject constructor(
    private val jobPublisher: JobPublisher,
) : YawnParameterizedBackfill<DbCatalogTranslation, Parameters>() {

    override fun validate(config: BaseBackfillConfig<Parameters>): CreateBackfillConfig {
        val params = config.parameters

        // Validate locale string is parseable and supported
        try {
            LocaleKey.parse(params.locale)
        } catch (e: IllegalArgumentException) {
            throw IllegalArgumentException(
                "Invalid locale '${params.locale}'. Must be a valid locale key (e.g., 'de_DE', 'fr_FR', 'en').",
                e,
            )
        }

        // Validate table name by checking against all registered DbCatalogLocalizableEntity implementations
        require(params.tableName in VALID_TABLE_NAMES) {
            "Invalid table name '${params.tableName}'. Must be one of: ${VALID_TABLE_NAMES.sorted().joinToString(", ")}"
        }

        return super.validate(config)
    }

    override fun criteria(
        session: ReadSession,
        config: BackfillConfig<Parameters>,
    ): EntityYawnQueryBuilder<DbCatalogTranslation, *> {
        val params = config.parameters
        val localeKey = LocaleKey.parse(params.locale)

        val fieldIdentifier = FieldIdentifier.from("${params.tableName}.${params.columnName}.${params.entityId}")
            ?: error(
                "Invalid field identifier: ${params.tableName}.${params.columnName}.${params.entityId}",
            )

        val translation = CatalogTranslationQueries.singleOrNullByFieldIdentifierAndLocale(
            session = session,
            fieldIdentifier = fieldIdentifier,
            localeKey = localeKey,
        )

        requireNotNull(translation) {
            "Translation not found for ${params.tableName}.${params.columnName}, " +
                "entity ${params.entityId}, locale ${params.locale}"
        }

        return session.createYawnCriteria(DbCatalogTranslationTable) { translationCriteria ->
            addEq(translationCriteria.id, translation.id)
        }
    }

    override fun backfill(
        session: WriteSession,
        entity: DbCatalogTranslation,
        config: BackfillConfig<Parameters>,
    ) {
        CatalogTranslationOverrideSourceValidator.requireCanOverrideSource(source = entity.source, translationId = entity.id.id)

        val params = config.parameters
        val oldSource = entity.source
        val oldText = entity.text

        if (config.dryRun) {
            logger.info(
                message = "Would override translation",
                metadata = mapOf<String, Any>(
                    "translationId" to entity.id.id,
                    "table" to entity.localizableEntityTableName,
                    "column" to entity.localizableEntityColumnName,
                    "entityId" to (entity.localizableEntityId?.id ?: "null"),
                    "locale" to entity.localeKey.toString(),
                    "oldSource" to oldSource.name,
                    "newSource" to TranslationSource.OVERRIDE.name,
                    "oldText" to oldText,
                    "newText" to params.translationText,
                ),
            )
            return
        }

        entity.source = TranslationSource.OVERRIDE
        entity.setText(session, params.translationText)

        session.update(entity)
        jobPublisher.publish(BumpEntityVersionJob.fromDbTranslation(session, entity))

        logger.info(
            message = "Overrode translation",
            metadata = mapOf<String, Any>(
                "translationId" to entity.id.id,
                "table" to entity.localizableEntityTableName,
                "column" to entity.localizableEntityColumnName,
                "entityId" to (entity.localizableEntityId?.id ?: "null"),
                "locale" to entity.localeKey.toString(),
                "oldSource" to oldSource.name,
                "newSource" to TranslationSource.OVERRIDE.name,
                "oldText" to oldText,
                "newText" to params.translationText,
            ),
        )
    }

    /**
     * Parameters for overriding a catalog translation.
     */
    data class Parameters(
        @Description("DB table name in snake case (e.g., 'products', 'brands')")
        val tableName: String,
        @Description("DB column name in snake case (e.g., 'name', 'description')")
        val columnName: String,
        @Description("Entity ID (not token) to override translation for")
        val entityId: String,
        @Description("Locale key (e.g., 'de_DE', 'fr_FR', 'en_US')")
        val locale: String,
        @Description("The override text to set for this translation")
        val translationText: String,
    )
}
