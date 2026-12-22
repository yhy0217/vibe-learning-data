package com.faire.catalogs.settings

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.TAXONOMY_ATTRIBUTE
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.core.logging.proto.ProductArea
import com.faire.settings.definitions.ConfigurationSetting
import com.faire.settings.definitions.FeatureToggleSetting
import com.faire.settings.definitions.SettingIdentifierType
import com.faire.settings.definitions.SettingIdentifierType.NoIdentifier
import com.faire.settings.definitions.collections.ObjectSettingsCollectionDefinition

object CatalogsTranslatedStringsSettings : ObjectSettingsCollectionDefinition(ProductArea.TRANSLATIONS) {
    val CATALOGS_MACHINE_TRANSLATION_RESULTS_TRANSACTION_CHUNK_SIZE by configuration(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = """
        Limit the transaction size when processing machine translation results from the translator service. Some
        results can get rather large, and processing them in a single chunk can lead to transaction deadlocks and
        timeouts.
          """,
        defaultValue = 1000,
        defaultTestValue = 5,
    )

    val CATALOGS_MACHINE_TRANSLATION_RESULTS_JOB_PUBLISHING_BATCH_SIZE: ConfigurationSetting<Int, Unit> by
        configuration(
            identifierType = NoIdentifier,
            docs = """
        Number of translation results to process in a single CatalogsBatchProcessMachineTranslationResultsJob.
            """.trimIndent(),
            defaultValue = 50,
            defaultTestValue = 2,
        )

    val CATALOGS_TRANSLATION_BACKFILL_BATCH_SIZE: ConfigurationSetting<Int, Unit> by
        configuration(
            identifierType = NoIdentifier,
            docs = """
        Number of translation results to process in a single txn in MoveTranslationStringsToLockedLocaleBackfill.
            """.trimIndent(),
            defaultValue = 50,
            defaultTestValue = 2,
        )

    val ENABLE_DYNAMO_LOCALIZATION_READS_FOR_TAXONOMY_TYPES_IN_CATALOGS_261130:
        FeatureToggleSetting<Boolean, Token<TAXONOMY_TYPE>> by featureToggle(
            identifierType = SettingIdentifierType.TaxonomyTypeToken,
            docs = """
            Enables the Dynamo localization read path for taxonomy types in catalogs. English reads keep using the
            entity columns. When off, reads use the CRDB localized data tables.
            """.trimIndent(),
            defaultValue = false,
            defaultTestValue = true,
            notifyAfter = "2027-05-30",
        )

    val ENABLE_DYNAMO_LOCALIZATION_READS_FOR_TAXONOMY_ATTRIBUTES_IN_CATALOGS_261130:
        FeatureToggleSetting<Boolean, Token<TAXONOMY_ATTRIBUTE>> by featureToggle(
            identifierType = SettingIdentifierType.TaxonomyAttributeToken,
            docs = """
            Enables the Dynamo localization read path for taxonomy attributes and their values in catalogs. Values use
            the parent attribute token. English reads keep using the entity columns. When off, reads use the CRDB
            localized data tables.
            """.trimIndent(),
            defaultValue = false,
            defaultTestValue = true,
            notifyAfter = "2027-05-30",
        )

    val ENABLE_DYNAMO_LOCALIZATION_WRITES_IN_CATALOGS_260427: FeatureToggleSetting<Boolean, Token<PRODUCT>> by featureToggle(
        identifierType = SettingIdentifierType.ProductToken,
        docs = """
            Gates the machine-translation fan-out on the new DynamoDB localization path for a product.
            NOTE: despite the name, this no longer gates source = USER writes — those land
            unconditionally for every DynamoLocalizable write (see
            DISABLE_UNCONDITIONAL_DYNAMO_LOCALIZATION_SOURCE_WRITES). When enabled, LocalizationUpdateJob
            additionally fans out MT to target locales; when disabled, only the source rows are written
            so we do not double translation load against the legacy CRDB flow.
            Independent of the product read path, which always uses Dynamo.
            Existing CRDB writes are unaffected.
        """.trimIndent(),
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2026-10-27",
        productArea = ProductArea.TRANSLATIONS,
    )

    val DISABLE_LOCALIZATION_KEY_INDEX_IN_CATALOGS_261016: FeatureToggleSetting<Boolean, Unit> by featureToggle(
        identifierType = NoIdentifier,
        docs = """
            Kill-switch for the localization key index of catalogs products. When false, products and their options
            resolve localizable string ids from a per-product index cached in Redis instead of reading them off child
            entities and walking child collections on every localize. When true (kill engaged), the index cache is
            neither read nor written and localize reads the string ids off the entities as before.
        """.trimIndent(),
        defaultValue = true,
        defaultTestValue = false,
        notifyAfter = "2026-11-16",
        recordAccessInActionMetadata = false,
    )

    val ENABLE_MACHINE_TRANSLATED_ENGLISH_FIELD_UPDATE_FROM_TRANSLATOR_EVENT_260717:
        FeatureToggleSetting<Boolean, Token<PRODUCT>> by featureToggle(
            identifierType = SettingIdentifierType.ProductToken,
            docs = """
            Gates the catalog product write when persisting an English machine translation completed by translator
            (TranslationCompletedEvent). Placed at the write so the whole pipeline (event -> consumer -> job)
            can be exercised with this off before committing any writes.
            """.trimIndent(),
            defaultValue = false,
            defaultTestValue = true,
            notifyAfter = "2027-07-17",
            productArea = ProductArea.TRANSLATIONS,
        )
}
