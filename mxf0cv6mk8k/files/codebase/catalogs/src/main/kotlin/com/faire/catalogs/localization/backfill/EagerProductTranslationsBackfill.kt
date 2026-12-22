package com.faire.catalogs.localization.backfill

import app.cash.backfila.client.Description
import com.faire.backfila.client.BackfillConfig
import com.faire.backfila.client.BaseBackfillConfig
import com.faire.backfila.client.CreateBackfillConfig
import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.catalogs.persistence.entities.DbCatalogProductTable
import com.faire.catalogs.persistence.entities.DbCatalogProductVariationMap
import com.faire.catalogs.persistence.entities.DbCatalogProductVariationMapEntry
import com.faire.catalogs.persistence.entities.DbCatalogProductVariationMapEntryValue
import com.faire.catalogs.persistence.queries.ProductVariationMapQueries
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.mapToSet
import com.faire.common.trimToNull
import com.faire.core.common.NeverNotify
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.LogMetadataKeys
import com.faire.core.logging.Logger
import com.faire.core.logging.LoggingMdc
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.localization.DbBaseLocalizedData
import com.faire.localization.LocaleKey
import com.faire.localization.Translation
import com.faire.localization.TranslationSource
import com.faire.persistence.CreateOrUpdateResult
import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.entity_backfill.YawnParameterizedBackfill
import com.faire.proto.data.Product
import com.faire.settings.LocalizationSetting
import com.faire.settings.Settings
import com.faire.translator.client.backfill.LocalizationBackfillEnabledChecker
import com.faire.translator.client.jobs.RequestMachineTranslationJob
import com.faire.translator.client.machine_translations.TranslationRequestService
import com.faire.translator.client.machine_translations.TranslationToRequest
import com.faire.yawn.criteria.builder.EntityYawnQueryBuilder
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime

private const val DEFAULT_STUCK_FOR_AT_LEAST_HOURS = 2

private val logger = Logger.getLogger(ProductArea.TRANSLATIONS)

/**
 * Backfills eager translations for all non-deleted products into every locale in
 * [LocalizationSetting.PENDING_LOCALES] that does not yet have a localized-data entry.
 *
 * For products: only the name translation is created; description and short_description are
 * intentionally left blank so they remain on-demand at page-load time.
 *
 * For variation map entries and entry values: all translation fields are created (each has only one).
 *
 * All creates are done in the same transaction as the product iteration, so the resulting
 * parent version bumps are de-duplicated by the catalogs versioning system.
 *
 * The backfill is idempotent: locales that already have a localized-data entry are skipped. That also means it cannot
 * repair a name whose machine translation was requested but never came back — the locale row exists, so the locale is
 * not "missing" and nothing asks again. Set [Params.reTranslateStuckNamesInState] to re-request those rows too.
 *
 * ############################################################################################
 * # ANYONE RUNNING THIS BACKFILL MUST MONITOR THE DATADOG NOTEBOOK BELOW FOR DOWNSTREAM IMPACT #
 * # https://faire.datadoghq.com/notebook/14976925/eager-product-backfill-pipeline                #
 * ############################################################################################
 */
@TagProductArea(ProductArea.TRANSLATIONS)
@NeverNotify
@Singleton
internal class EagerProductTranslationsBackfill @Inject constructor(
    private val translationRequestService: TranslationRequestService,
    private val jobPublisher: JobPublisher,
    private val settings: Settings,
    private val transactor: Transactor,
    private val clock: Clock,
) : YawnParameterizedBackfill<DbCatalogProduct, EagerProductTranslationsBackfill.Params>() {

    override fun runBatch(keys: List<Id<DbCatalogProduct>>, config: BackfillConfig<Params>) {
        LoggingMdc.withLoggingContext(mapOf(LogMetadataKeys.TRANSACTION_CALLER_CLASS_NAME to this.javaClass.name)) {
            transactor.callPrimary { session ->
                session.setReadOnly(config.dryRun)
                val products = session.createYawnCriteria(DbCatalogProductTable) { product ->
                    addIn(product.id, keys)
                }.list()
                val variationMapsByToken = ProductVariationMapQueries
                    .findByProductTokens(session, products.mapToSet { it.token })
                    .associateBy { it.productToken }
                for (product in products) {
                    processProduct(session, product, config, variationMapsByToken)
                }
                session.setReadOnly(false)
            }
        }
    }

    override fun backfill(session: WriteSession, entity: DbCatalogProduct, config: BackfillConfig<Params>) {
        processProduct(session, entity, config, variationMapsByToken = null)
    }

    private fun processProduct(
        session: WriteSession,
        entity: DbCatalogProduct,
        config: BackfillConfig<Params>,
        variationMapsByToken: Map<Token<PRODUCT>, DbCatalogProductVariationMap>?,
    ) {
        if (config.dryRun) {
            logger.info(
                "Dry run - skipping EagerProductTranslationsBackfill for product ${entity.token}",
                mapOf("productToken" to entity.token),
            )
            return
        }

        if (!entity.shouldBeTranslated()) return

        val pendingLocales = settings.get(LocalizationSetting.PENDING_LOCALES)
        val translationSource = settings.get(LocalizationSetting.DEFAULT_MACHINE_TRANSLATION_SOURCE)
        val allTranslationsToRequest = mutableSetOf<TranslationToRequest>()

        allTranslationsToRequest += reRequestsForStuckNames(session, entity, config)
        backfillProductName(session, entity, pendingLocales, translationSource, allTranslationsToRequest)
        backfillVariations(session, entity, pendingLocales, translationSource, allTranslationsToRequest, variationMapsByToken)

        if (allTranslationsToRequest.isNotEmpty()) {
            jobPublisher.publish(
                RequestMachineTranslationJob(allTranslationsToRequest, shouldUseLocalTranslations = false),
            )
        }
    }

    private fun reRequestsForStuckNames(
        session: WriteSession,
        entity: DbCatalogProduct,
        config: BackfillConfig<Params>,
    ): Set<TranslationToRequest> {
        val state = config.parameters.stuckNameTranslationState ?: return setOf()
        val staleBefore = clock.currentDateTime().minusHours(config.parameters.stuckForAtLeastHours)

        val stuckNames = entity.localizedData
            .mapNotNull { it.nameTranslation }
            .filter { it.state == state && it.updatedAt.isBefore(staleBefore) }

        return translationRequestService.determineTranslationsToRequestForStuckTranslations(
            session = session,
            stuckTranslations = stuckNames,
        )
    }

    private fun backfillProductName(
        session: WriteSession,
        entity: DbCatalogProduct,
        pendingLocales: Set<LocaleKey>,
        translationSource: TranslationSource,
        allTranslationsToRequest: MutableSet<TranslationToRequest>,
    ) {
        val existingLocales = entity.localizedData.mapToSet { it.localeKey }
        val missingLocales = pendingLocales.minus(existingLocales)
        if (missingLocales.isEmpty()) return

        val sourceData = entity.getDataForOriginalLocale() ?: return
        val sourceNameTranslation = sourceData.nameTranslation ?: return

        val createResults = mutableSetOf<CreateOrUpdateResult<out DbBaseLocalizedData>>()

        for (locale in missingLocales) {
            val nameTranslation = sourceNameTranslation.createForNewLocale(session, translationSource, locale)
            val localizedData = DbCatalogProduct.DbLocalizedData().apply {
                init(entity, locale)
                this.nameTranslation = nameTranslation
            }
            session.save(localizedData)
            entity.localizedData.add(localizedData)
            createResults.add(CreateOrUpdateResult.Created(session, localizedData))
        }

        allTranslationsToRequest += translationRequestService.determineTranslationsToRequestForBackfill(
            session = session,
            entity = sourceData,
            localizedEntityCreateSet = createResults,
        )
    }

    private fun backfillVariations(
        session: WriteSession,
        entity: DbCatalogProduct,
        pendingLocales: Set<LocaleKey>,
        translationSource: TranslationSource,
        allTranslationsToRequest: MutableSet<TranslationToRequest>,
        variationMapsByToken: Map<Token<PRODUCT>, DbCatalogProductVariationMap>?,
    ) {
        val variationMap = if (variationMapsByToken != null) {
            variationMapsByToken[entity.token]
        } else {
            ProductVariationMapQueries.singleOrNullByProductToken(session, entity.token)
        } ?: return
        for (mapEntry in variationMap.entries) {
            backfillVariationEntry(session, mapEntry, pendingLocales, translationSource, allTranslationsToRequest)
            for (entryValue in mapEntry.valueEntries) {
                backfillVariationValue(session, entryValue, pendingLocales, translationSource, allTranslationsToRequest)
            }
        }
    }

    private fun backfillVariationEntry(
        session: WriteSession,
        mapEntry: DbCatalogProductVariationMapEntry,
        pendingLocales: Set<LocaleKey>,
        translationSource: TranslationSource,
        allTranslationsToRequest: MutableSet<TranslationToRequest>,
    ) {
        val sourceData = mapEntry.getDataForOriginalLocale() ?: return
        val existingLocales = mapEntry.localizedData.mapToSet { it.localeKey }
        val missingLocales = pendingLocales.minus(existingLocales)
        if (missingLocales.isEmpty()) return

        val createResults = translationRequestService.createMissingDataForBackfill(
            session = session,
            entity = sourceData,
            targetLocales = missingLocales,
            source = translationSource,
        )

        allTranslationsToRequest += translationRequestService.determineTranslationsToRequestForBackfill(
            session = session,
            entity = sourceData,
            localizedEntityCreateSet = createResults,
        )
    }

    private fun backfillVariationValue(
        session: WriteSession,
        entryValue: DbCatalogProductVariationMapEntryValue,
        pendingLocales: Set<LocaleKey>,
        translationSource: TranslationSource,
        allTranslationsToRequest: MutableSet<TranslationToRequest>,
    ) {
        val sourceData = entryValue.getDataForOriginalLocale() ?: return
        val existingLocales = entryValue.localizedData.mapToSet { it.localeKey }
        val missingLocales = pendingLocales.minus(existingLocales)
        if (missingLocales.isEmpty()) return

        val createResults = translationRequestService.createMissingDataForBackfill(
            session = session,
            entity = sourceData,
            targetLocales = missingLocales,
            source = translationSource,
        )

        allTranslationsToRequest += translationRequestService.determineTranslationsToRequestForBackfill(
            session = session,
            entity = sourceData,
            localizedEntityCreateSet = createResults,
        )
    }

    override fun criteria(
        session: ReadSession,
        config: BackfillConfig<Params>,
    ): EntityYawnQueryBuilder<DbCatalogProduct, *> {
        LocalizationBackfillEnabledChecker.requireLocalizationBackfillEnabled(settings)

        val createdAfter = config.parameters.createdAfter?.let { DateTime.parse(it) }
        val createdBefore = config.parameters.createdBefore?.let { DateTime.parse(it) }

        return session.createYawnCriteria(DbCatalogProductTable) { product ->
            addNotEq(product.states.lifecycleState, Product.LifecycleState.SOFT_DELETED)
            if (createdAfter != null) addGe(product.createdAt, createdAfter)
            if (createdBefore != null) addLe(product.createdAt, createdBefore)
        }
    }

    override fun validate(config: BaseBackfillConfig<Params>): CreateBackfillConfig {
        val createdAfterString = config.parameters.createdAfter
        val createdBeforeString = config.parameters.createdBefore

        val createdAfter = createdAfterString?.let {
            try {
                DateTime.parse(it)
            } catch (e: Exception) {
                throw IllegalArgumentException(
                    "Invalid createdAfter format. Must be yyyy-MM-ddTHH:mm:ss.SSSZ",
                    e,
                )
            }
        }
        val createdBefore = createdBeforeString?.let {
            try {
                DateTime.parse(it)
            } catch (e: Exception) {
                throw IllegalArgumentException(
                    "Invalid createdBefore format. Must be yyyy-MM-ddTHH:mm:ss.SSSZ",
                    e,
                )
            }
        }

        if (createdAfter != null && createdBefore != null) {
            require(createdAfter.isBefore(createdBefore)) {
                "createdAfter must be before createdBefore ($createdBeforeString)"
            }
        }

        return super.validate(config)
    }

    data class Params(
        @Description("Optional lower bound on product.createdAt (format: yyyy-MM-ddTHH:mm:ss.SSSZ)")
        val createdAfter: String? = null,
        @Description("Optional upper bound on product.createdAt (format: yyyy-MM-ddTHH:mm:ss.SSSZ)")
        val createdBefore: String? = null,
        @Description(
            "Optional Translation.State name, e.g. PENDING: also re-request product name translations already stuck " +
                "in that state, which filling in missing locales cannot repair. Leave blank to skip.",
        )
        val reTranslateStuckNamesInState: String? = null,
        @Description(
            "Grace period for the above: only re-request names last updated more than this many hours ago, since a " +
                "more recent one may still be in flight rather than stuck.",
        )
        val stuckForAtLeastHours: Int = DEFAULT_STUCK_FOR_AT_LEAST_HOURS,
    ) {
        val stuckNameTranslationState: Translation.State? =
            reTranslateStuckNamesInState?.trimToNull()?.let { Translation.State.valueOf(it) }
    }
}
