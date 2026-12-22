package com.faire.catalogs.settings

import com.faire.catalogs.settings.CatalogsTranslatedStringsSettings.CATALOGS_MACHINE_TRANSLATION_RESULTS_JOB_PUBLISHING_BATCH_SIZE
import com.faire.catalogs.settings.CatalogsTranslatedStringsSettings.CATALOGS_MACHINE_TRANSLATION_RESULTS_TRANSACTION_CHUNK_SIZE
import com.faire.catalogs.settings.CatalogsTranslatedStringsSettings.CATALOGS_TRANSLATION_BACKFILL_BATCH_SIZE
import com.faire.catalogs.settings.CatalogsTranslatedStringsSettings.DISABLE_LOCALIZATION_KEY_INDEX_IN_CATALOGS_261016
import com.faire.catalogs.settings.CatalogsTranslatedStringsSettings.ENABLE_DYNAMO_LOCALIZATION_READS_FOR_TAXONOMY_ATTRIBUTES_IN_CATALOGS_261130
import com.faire.catalogs.settings.CatalogsTranslatedStringsSettings.ENABLE_DYNAMO_LOCALIZATION_READS_FOR_TAXONOMY_TYPES_IN_CATALOGS_261130
import com.faire.catalogs.settings.CatalogsTranslatedStringsSettings.ENABLE_DYNAMO_LOCALIZATION_WRITES_IN_CATALOGS_260427
import com.faire.catalogs.settings.CatalogsTranslatedStringsSettings.ENABLE_MACHINE_TRANSLATED_ENGLISH_FIELD_UPDATE_FROM_TRANSLATOR_EVENT_260717
import com.faire.settings.configuration.SettingConfigurationModule

internal object CatalogsTranslatedStringSettingsModule : SettingConfigurationModule(CatalogsTranslatedStringsSettings) {
    override fun configureValues() {
        setting(CATALOGS_MACHINE_TRANSLATION_RESULTS_TRANSACTION_CHUNK_SIZE) {
            staging { singleValue { 20 } }
            // Slightly more than the total number of locales.
            // Ensures that most batches can include all locales for a single entity.
            production { singleValue { 20 } }
        }

        setting(CATALOGS_MACHINE_TRANSLATION_RESULTS_JOB_PUBLISHING_BATCH_SIZE) {
            productionAndStaging { singleValue { 50 } }
        }

        setting(CATALOGS_TRANSLATION_BACKFILL_BATCH_SIZE) {
            productionAndStaging { singleValue { 50 } }
        }

        setting(ENABLE_DYNAMO_LOCALIZATION_READS_FOR_TAXONOMY_TYPES_IN_CATALOGS_261130) {
            staging { singleValue { true } }
            production {
                segments {
                    testSegment("overrideAsTrue") {
                        directValue = true
                    }
                    default {
                        directValue = true
                    }
                }
            }
        }

        setting(ENABLE_DYNAMO_LOCALIZATION_READS_FOR_TAXONOMY_ATTRIBUTES_IN_CATALOGS_261130) {
            staging { singleValue { true } }
            production {
                segments {
                    testSegment("overrideAsTrue") {
                        directValue = true
                    }
                    default {
                        directValue = true
                    }
                }
            }
        }

        setting(ENABLE_DYNAMO_LOCALIZATION_WRITES_IN_CATALOGS_260427) {
            staging { singleValue { true } }
            production { singleValue { false } }
        }

        setting(DISABLE_LOCALIZATION_KEY_INDEX_IN_CATALOGS_261016) {
            staging { singleValue { false } }
            production { singleValue { false } }
        }

        setting(ENABLE_MACHINE_TRANSLATED_ENGLISH_FIELD_UPDATE_FROM_TRANSLATOR_EVENT_260717) {
            staging { singleValue { false } }
            production { singleValue { false } }
        }
    }
}
