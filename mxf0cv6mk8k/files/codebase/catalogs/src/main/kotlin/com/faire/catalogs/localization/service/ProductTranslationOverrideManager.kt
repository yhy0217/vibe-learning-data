package com.faire.catalogs.localization.service

import com.faire.api.requireRequest
import com.faire.brand.BrandCatalogLocaleKeyProvider
import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.catalogs.persistence.translations.entities.DbCatalogTranslation
import com.faire.common.Descriptions.MAX_SHORT_DESCRIPTION_LENGTH
import com.faire.common.enumValueOrNull
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.localization.InternalTranslationOverride
import com.faire.core.localization.LocalizableStringExtractor
import com.faire.core.localization.TranslationOverrideManager
import com.faire.core.localization.persistence.LocalizationDataAccessor
import com.faire.localization.DbBaseLocalizedData
import com.faire.localization.LocaleKey
import com.faire.localization.LocalizableField
import com.faire.localization.LocalizableStringId
import com.faire.localization.TranslationSource
import com.faire.persistence.CreateOrUpdateResult
import com.faire.persistence.WriteSession
import com.faire.product.ProductsTableDatabaseConstraints.DESCRIPTION_MAX_LENGTH
import com.faire.product.ProductsTableDatabaseConstraints.NAME_MAX_LENGTH
import com.faire.proto.data.Product
import com.faire.settings.LocalizationSetting.DEFAULT_MACHINE_TRANSLATION_SOURCE
import com.faire.settings.Settings
import com.faire.translator.client.LocalizationSourceLocaleContext
import com.faire.translator.client.jobs.LocalizationOverrideRemoveEntry
import com.faire.translator.client.jobs.LocalizationOverrideRemoveJob
import com.faire.translator.client.jobs.LocalizationTranslationSetEntry
import com.faire.translator.client.jobs.LocalizationTranslationSetJob
import com.faire.translator.client.machine_translations.NewLocaleTranslationRequester
import jakarta.inject.Inject
import jakarta.inject.Singleton
import kotlin.reflect.KMutableProperty1
import kotlin.reflect.KProperty1
import com.faire.core.localization.persistence.Translation as DynamoTranslation

@Singleton
class ProductTranslationOverrideManager @Inject internal constructor(
    private val brandCatalogLocaleKeyProvider: BrandCatalogLocaleKeyProvider,
    private val settings: Settings,
    private val jobPublisher: JobPublisher,
    private val localizableStringExtractor: LocalizableStringExtractor,
    private val newLocaleTranslationRequester: NewLocaleTranslationRequester,
    private val localizationDataAccessor: LocalizationDataAccessor,
    private val sourceLocaleContext: LocalizationSourceLocaleContext,
) : TranslationOverrideManager<
    DbCatalogProduct.DbLocalizedData,
    DbCatalogTranslation,
    DbCatalogProduct,
    >() {

    override fun overrideTranslations(
        session: WriteSession,
        dbLocalizableEntity: DbCatalogProduct,
        translationOverrides: List<InternalTranslationOverride>,
    ) {
        if (translationOverrides.any { it.value != null }) {
            val catalogLocales = brandCatalogLocaleKeyProvider.getActiveBrandCatalogLocales(dbLocalizableEntity.brandToken)
            requireRequest(translationOverrides.all { it.localeKey in catalogLocales }) {
                "Translation overrides must only be for catalog locales"
            }
        }

        val remainingOverrides = routeSourceLocaleOverrides(session, dbLocalizableEntity, translationOverrides)

        val overridesWithExistingCrdbOverride = remainingOverrides.map { override ->
            override to (
                override.value.isNullOrBlank() &&
                    hasExistingCrdbOverride(session, dbLocalizableEntity, override)
                )
        }

        val normalizedTranslationOverrides = remainingOverrides.map { override ->
            val value = override.value
            if (value != null && value.isBlank()) {
                InternalTranslationOverride(override.fieldName, "", override.localeKey)
            } else {
                override
            }
        }

        super.overrideTranslations(session, dbLocalizableEntity, normalizedTranslationOverrides)

        syncOverridesToDynamo(session, dbLocalizableEntity, overridesWithExistingCrdbOverride)
    }

    /**
     * Overrides on the locale holding a field's USER source would be rejected by the Dynamo source row, so a changed
     * value is applied as a source edit and an unchanged one is dropped. A base value set in the same locale earlier in
     * the request wins over the override. Returns the overrides that still go through the override path.
     */
    private fun routeSourceLocaleOverrides(
        session: WriteSession,
        dbProduct: DbCatalogProduct,
        translationOverrides: List<InternalTranslationOverride>,
    ): List<InternalTranslationOverride> {
        val dynamoUserSourcesByField = mutableMapOf<String, DynamoTranslation?>()
        val (sourceLocaleOverrides, remainingOverrides) = translationOverrides.partition { override ->
            isOnUserSourceLocale(session, dbProduct, override) { fieldName ->
                if (fieldName !in dynamoUserSourcesByField) {
                    dynamoUserSourcesByField[fieldName] = resolveLocalizableStringId(session, dbProduct, fieldName)
                        ?.let { localizationDataAccessor.getUserSourceTranslation(it) }
                }
                dynamoUserSourcesByField[fieldName]
            }
        }
        val sourceEdits = sourceLocaleOverrides.filter { override ->
            val stringId = resolveLocalizableStringId(session, dbProduct, override.fieldName) ?: return@filter false
            val sourceText = getSourcePropertyFromFieldName(override.fieldName)?.get(dbProduct) as String?
            sourceLocaleContext.getSourceLocale(stringId) != override.localeKey &&
                override.value?.trim() != sourceText?.trim()
        }
        applySourceEdits(session, dbProduct, sourceEdits)
        return remainingOverrides
    }

    private fun getLocalizableFieldFromFieldName(fieldName: String): LocalizableField? {
        return when (enumValueOrNull<Product.TranslatableField>(fieldName)) {
            Product.TranslatableField.NAME -> LocalizableField.PRODUCTS__NAME
            Product.TranslatableField.DESCRIPTION -> LocalizableField.PRODUCTS__DESCRIPTION
            Product.TranslatableField.SHORT_DESCRIPTION -> LocalizableField.PRODUCTS__SHORT_DESCRIPTION
            Product.TranslatableField.TRANSLATABLE_FIELD_UNKNOWN, null -> null
        }
    }

    private fun isOnUserSourceLocale(
        session: WriteSession,
        dbProduct: DbCatalogProduct,
        translationOverride: InternalTranslationOverride,
        getDynamoUserSource: (fieldName: String) -> DynamoTranslation?,
    ): Boolean {
        if (translationOverride.value.isNullOrBlank()) return false
        val sourceText = getSourcePropertyFromFieldName(translationOverride.fieldName)?.get(dbProduct) ?: return false

        val crdbTranslation = getTranslation(session, dbProduct, translationOverride)
        if (crdbTranslation?.source == TranslationSource.USER && crdbTranslation.text == sourceText) return true

        val dynamoSource = getDynamoUserSource(translationOverride.fieldName) ?: return false
        return dynamoSource.locale == translationOverride.localeKey && dynamoSource.text == sourceText
    }

    private fun applySourceEdits(
        session: WriteSession,
        dbProduct: DbCatalogProduct,
        sourceEdits: List<InternalTranslationOverride>,
    ) {
        for (sourceEdit in sourceEdits) {
            val value = sourceEdit.value ?: continue
            val field = getLocalizableFieldFromFieldName(sourceEdit.fieldName) ?: continue
            sourceLocaleContext.setSourceLocale(dbProduct, field, sourceEdit.localeKey)
            when (enumValueOrNull<Product.TranslatableField>(sourceEdit.fieldName)) {
                Product.TranslatableField.NAME -> {
                    requireRequest(value.length <= NAME_MAX_LENGTH) {
                        "Name must be at most $NAME_MAX_LENGTH characters"
                    }
                    dbProduct.setName(session, value, sourceEdit.localeKey)
                    if (sourceEdit.localeKey == LocaleKey.ENGLISH) {
                        dbProduct.machineTranslatedEnglishName = value
                    }
                }
                Product.TranslatableField.DESCRIPTION -> {
                    requireRequest(value.length <= DESCRIPTION_MAX_LENGTH) {
                        "Description must be at most $DESCRIPTION_MAX_LENGTH characters"
                    }
                    dbProduct.setDescription(session, value, sourceEdit.localeKey)
                    if (sourceEdit.localeKey == LocaleKey.ENGLISH) {
                        dbProduct.machineTranslatedEnglishDescription = value
                    }
                }
                Product.TranslatableField.SHORT_DESCRIPTION -> {
                    requireRequest(value.length <= MAX_SHORT_DESCRIPTION_LENGTH) {
                        "Short description must be at most $MAX_SHORT_DESCRIPTION_LENGTH characters"
                    }
                    dbProduct.setShortDescription(session, value, sourceEdit.localeKey)
                }
                Product.TranslatableField.TRANSLATABLE_FIELD_UNKNOWN, null -> Unit
            }
        }
    }

    private fun getTranslation(
        session: WriteSession,
        dbProduct: DbCatalogProduct,
        translationOverride: InternalTranslationOverride,
    ): DbCatalogTranslation? {
        val dataForLocale = dbProduct.getDataForLocale(translationOverride.localeKey) ?: return null
        val notNullFieldProperty = getNotNullFieldPropertyFromFieldName(translationOverride.fieldName)
        if (notNullFieldProperty != null) return notNullFieldProperty.get(dataForLocale)

        return getNullableFieldPropertyFromFieldName(translationOverride.fieldName)?.get(dataForLocale)
    }

    private fun hasExistingCrdbOverride(
        session: WriteSession,
        dbProduct: DbCatalogProduct,
        translationOverride: InternalTranslationOverride,
    ): Boolean {
        return getTranslation(session, dbProduct, translationOverride)?.source == TranslationSource.OVERRIDE
    }

    private fun syncOverridesToDynamo(
        session: WriteSession,
        dbProduct: DbCatalogProduct,
        overridesWithExistingCrdbOverride: List<Pair<InternalTranslationOverride, Boolean>>,
    ) {
        val sets = overridesWithExistingCrdbOverride.mapNotNull { (override, _) ->
            override.takeIf { !it.value.isNullOrBlank() }
        }
        val removes = overridesWithExistingCrdbOverride.mapNotNull { (override, hadExistingCrdbOverride) ->
            override.takeIf { it.value.isNullOrBlank() && hadExistingCrdbOverride }
        }

        val setEntries = sets.mapNotNull { override ->
            val localizableStringId = resolveLocalizableStringId(session, dbProduct, override.fieldName)
                ?: return@mapNotNull null
            LocalizationTranslationSetEntry(
                localizableStringId = localizableStringId,
                locale = override.localeKey,
                text = override.value!!,
                version = dbProduct.version,
            )
        }
        if (setEntries.isNotEmpty()) {
            jobPublisher.publish(
                LocalizationTranslationSetJob(
                    rootEntityId = dbProduct.token.id,
                    entries = setEntries,
                ),
            )
        }

        val removeEntries = removes.mapNotNull { override ->
            val localizableStringId = resolveLocalizableStringId(session, dbProduct, override.fieldName)
                ?: return@mapNotNull null
            LocalizationOverrideRemoveEntry(
                localizableStringId = localizableStringId,
                locale = override.localeKey,
            )
        }
        if (removeEntries.isNotEmpty()) {
            jobPublisher.publish(
                LocalizationOverrideRemoveJob(
                    rootEntityId = dbProduct.token.id,
                    entries = removeEntries,
                ),
            )
        }
    }

    private fun resolveLocalizableStringId(
        session: WriteSession,
        dbProduct: DbCatalogProduct,
        fieldName: String,
    ): LocalizableStringId? {
        val sourceProperty = getSourcePropertyFromFieldName(fieldName) ?: return null
        return localizableStringExtractor.getStringId(dbProduct, sourceProperty)
    }

    private fun getSourcePropertyFromFieldName(fieldName: String): KProperty1<DbCatalogProduct, *>? {
        val field = enumValueOrNull<Product.TranslatableField>(fieldName) ?: return null

        return when (field) {
            Product.TranslatableField.TRANSLATABLE_FIELD_UNKNOWN -> null
            Product.TranslatableField.NAME -> DbCatalogProduct::name
            Product.TranslatableField.DESCRIPTION -> DbCatalogProduct::description
            Product.TranslatableField.SHORT_DESCRIPTION -> DbCatalogProduct::shortDescription
        }
    }

    override fun getNotNullFieldPropertyFromFieldName(
        fieldName: String,
    ): KMutableProperty1<DbCatalogProduct.DbLocalizedData, DbCatalogTranslation>? {
        val field = enumValueOrNull<Product.TranslatableField>(fieldName) ?: return null

        return when (field) {
            Product.TranslatableField.TRANSLATABLE_FIELD_UNKNOWN -> null
            Product.TranslatableField.NAME -> DbCatalogProduct.DbLocalizedData::nameTranslation
            Product.TranslatableField.DESCRIPTION -> null
            Product.TranslatableField.SHORT_DESCRIPTION -> null
        }
    }

    override fun getNullableFieldPropertyFromFieldName(
        fieldName: String,
    ): KMutableProperty1<DbCatalogProduct.DbLocalizedData, DbCatalogTranslation?>? {
        val field = enumValueOrNull<Product.TranslatableField>(fieldName) ?: return null

        return when (field) {
            Product.TranslatableField.TRANSLATABLE_FIELD_UNKNOWN -> null
            Product.TranslatableField.NAME -> null
            Product.TranslatableField.DESCRIPTION ->
                DbCatalogProduct.DbLocalizedData::descriptionTranslation
            Product.TranslatableField.SHORT_DESCRIPTION ->
                DbCatalogProduct.DbLocalizedData::shortDescriptionTranslation
        }
    }

    override fun getDefaultMachineTranslationSource(): TranslationSource {
        return settings.get(DEFAULT_MACHINE_TRANSLATION_SOURCE)
    }

    override fun createLocalizedDataForNewLocales(
        session: WriteSession,
        dbDataForOriginalLocale: DbCatalogProduct.DbLocalizedData,
        localeKeys: Set<LocaleKey>,
    ): Set<CreateOrUpdateResult<out DbBaseLocalizedData>> {
        return newLocaleTranslationRequester.createLocalizedData(session, dbDataForOriginalLocale, localeKeys)
    }

    override fun requestMachineTranslationsForNewLocales(
        session: WriteSession,
        dbDataForOriginalLocale: DbCatalogProduct.DbLocalizedData,
        createdLocalizedData: Set<CreateOrUpdateResult<out DbBaseLocalizedData>>,
    ) {
        newLocaleTranslationRequester.requestMachineTranslations(session, dbDataForOriginalLocale, createdLocalizedData)
    }
}
