package com.faire.catalogs.bulk_products

import com.faire.catalogs.bulk_products.BulkProductsMigratingSharedSetting.ATTRIBUTE_COLUMN_IDENTIFIER_TO_ATTRIBUTE_TOKEN_V2
import com.faire.catalogs.bulk_products.BulkProductsMigratingSharedSetting.BPO_MAX_CATALOG_UPDATE_REQUISITION_CAPACITY
import com.faire.catalogs.bulk_products.BulkProductsMigratingSharedSetting.BRAND_BULK_PRODUCTS_ANNOTATED_FILE_MAX_BYTES
import com.faire.catalogs.bulk_products.BulkProductsMigratingSharedSetting.BRAND_BULK_PRODUCTS_ANNOTATED_FILE_MAX_ROWS
import com.faire.catalogs.bulk_products.BulkProductsMigratingSharedSetting.BRAND_BULK_PRODUCTS_ASYNC_EXPORT_MAX_PARTITION_SIZE
import com.faire.catalogs.bulk_products.BulkProductsMigratingSharedSetting.BRAND_BULK_PRODUCTS_EDIT_MAX_PRODUCT_OPTIONS
import com.faire.catalogs.bulk_products.BulkProductsMigratingSharedSetting.BRAND_BULK_PRODUCTS_FILE_MAX_ROWS
import com.faire.catalogs.bulk_products.BulkProductsMigratingSharedSetting.BRAND_BULK_PRODUCTS_MAX_BLANK_PRODUCT_NAME_ROWS
import com.faire.catalogs.bulk_products.BulkProductsMigratingSharedSetting.BULK_IMPORT_EXPRESS_QUEUE_THRESHOLD
import com.faire.catalogs.bulk_products.BulkProductsMigratingSharedSetting.BULK_IMPORT_IMAGE_DOWNLOAD_READ_TIMEOUT
import com.faire.catalogs.bulk_products.BulkProductsMigratingSharedSetting.BULK_LOG_ITERATOR_GET_PRODUCT_NAMES_FROM_DB
import com.faire.catalogs.bulk_products.BulkProductsMigratingSharedSetting.BULK_PRODUCT_EDITOR_ENABLED_CURRENCIES_220324
import com.faire.catalogs.bulk_products.BulkProductsMigratingSharedSetting.COLLECTION_BULK_ADD_PRODUCTS_FILE_MAX_BYTES
import com.faire.catalogs.bulk_products.BulkProductsMigratingSharedSetting.COLLECTION_BULK_ADD_PRODUCTS_FILE_MAX_ROWS
import com.faire.catalogs.bulk_products.BulkProductsMigratingSharedSetting.DEFAULT_BULK_IMPORT_IMAGE_DOWNLOAD_READ_TIMEOUT
import com.faire.catalogs.bulk_products.BulkProductsMigratingSharedSetting.ENABLED_LINESHEET_INGESTION_USER_TEMPLATES
import com.faire.catalogs.bulk_products.BulkProductsMigratingSharedSetting.ENABLE_BULK_IMAGE_MATCH_BY_PRODUCT_NAME_260728
import com.faire.catalogs.bulk_products.BulkProductsMigratingSharedSetting.ENABLE_BULK_PRODUCT_EXPORT_RUNS_261204
import com.faire.catalogs.bulk_products.BulkProductsMigratingSharedSetting.ENABLE_SHELF_LIFE_BULK_COLUMN_261021
import com.faire.catalogs.bulk_products.BulkProductsMigratingSharedSetting.ENABLE_SPLIT_BULK_IMPORT_JOBS_260911
import com.faire.catalogs.bulk_products.BulkProductsMigratingSharedSetting.ENABLE_WORKATO_BULK_IMPORTS_260827
import com.faire.catalogs.bulk_products.BulkProductsMigratingSharedSetting.HIDE_ASSISTED_CATALOG_FOR_LOW_POTENTIAL_BRANDS_260826
import com.faire.catalogs.bulk_products.BulkProductsMigratingSharedSetting.LARGE_CATALOG_EXPORT_RATE_LIMIT_MINUTES
import com.faire.catalogs.bulk_products.BulkProductsMigratingSharedSetting.LOW_POTENTIAL_ASSISTED_CATALOG_MIN_BRAND_AGE_DAYS
import com.faire.catalogs.bulk_products.BulkProductsMigratingSharedSetting.WORKATO_CONTENT_UPDATE_CLAIM_TIMEOUT_HOURS
import com.faire.common.Token
import com.faire.common.TokenType.TAXONOMY_ATTRIBUTE
import com.faire.common.toToken
import com.faire.core.money.CurrencyUnitConstants
import com.faire.proto.data.BulkUploadDocumentClassification.ETSY_TEMPLATE
import com.faire.proto.data.BulkUploadDocumentClassification.FAIRE_LEGACY_MULTI_IMAGE_COLUMN_TEMPLATE
import com.faire.proto.data.BulkUploadDocumentClassification.N41_TEMPLATE
import com.faire.proto.data.BulkUploadDocumentClassification.SHOPIFY_TEMPLATE
import com.faire.proto.data.BulkUploadDocumentClassification.WOO_COMMERCE_TEMPLATE
import com.faire.settings.configuration.SettingConfigurationModule
import org.jetbrains.annotations.VisibleForTesting
import org.joda.money.CurrencyUnit

private val BULK_PRODUCT_EDITOR_ENABLED_CURRENCIES = listOf(
    CurrencyUnit.USD,
    CurrencyUnit.CAD,
    CurrencyUnit.GBP,
    CurrencyUnit.EUR,
    CurrencyUnit.AUD,
    CurrencyUnitConstants.NZD,
    CurrencyUnitConstants.MXN,
)

internal class BulkProductsMigratingSharedSettingConfigurationModule :
    SettingConfigurationModule(BulkProductsMigratingSharedSetting) {
    override fun configureValues() {
        setting(BRAND_BULK_PRODUCTS_EDIT_MAX_PRODUCT_OPTIONS) {
            productionAndStaging {
                singleValue { 1000 }
            }
        }

        setting(BRAND_BULK_PRODUCTS_FILE_MAX_ROWS) {
            productionAndStaging {
                singleValue { 2000 }
            }
        }

        setting(BRAND_BULK_PRODUCTS_ANNOTATED_FILE_MAX_ROWS) {
            productionAndStaging {
                singleValue { 20_000 }
            }
        }

        setting(BRAND_BULK_PRODUCTS_ANNOTATED_FILE_MAX_BYTES) {
            productionAndStaging {
                singleValue { 5L * 1024 * 1024 }
            }
        }

        setting(COLLECTION_BULK_ADD_PRODUCTS_FILE_MAX_ROWS) {
            productionAndStaging {
                singleValue { 8_000 }
            }
        }

        setting(COLLECTION_BULK_ADD_PRODUCTS_FILE_MAX_BYTES) {
            productionAndStaging {
                singleValue { 10L * 1024 * 1024 }
            }
        }

        setting(BRAND_BULK_PRODUCTS_ASYNC_EXPORT_MAX_PARTITION_SIZE) {
            staging { singleValue { 6000 } }
            production { singleValue { 6000 } }
        }

        setting(BRAND_BULK_PRODUCTS_MAX_BLANK_PRODUCT_NAME_ROWS) {
            productionAndStaging {
                singleValue { 20 }
            }
        }

        setting(LARGE_CATALOG_EXPORT_RATE_LIMIT_MINUTES) {
            productionAndStaging {
                singleValue { 60 }
            }
        }

        setting(BULK_IMPORT_EXPRESS_QUEUE_THRESHOLD) {
            productionAndStaging {
                singleValue { 1000 }
            }
        }

        setting(BULK_LOG_ITERATOR_GET_PRODUCT_NAMES_FROM_DB) {
            staging { singleValue { true } }
            production { singleValue { true } }
        }

        setting(ENABLED_LINESHEET_INGESTION_USER_TEMPLATES) {
            staging {
                singleValue {
                    setOf(
                        ETSY_TEMPLATE,
                        WOO_COMMERCE_TEMPLATE,
                        FAIRE_LEGACY_MULTI_IMAGE_COLUMN_TEMPLATE,
                        SHOPIFY_TEMPLATE,
                        N41_TEMPLATE,
                    )
                }
            }
            production {
                singleValue {
                    setOf(
                        ETSY_TEMPLATE,
                        WOO_COMMERCE_TEMPLATE,
                        FAIRE_LEGACY_MULTI_IMAGE_COLUMN_TEMPLATE,
                        SHOPIFY_TEMPLATE,
                        N41_TEMPLATE,
                    )
                }
            }
        }

        setting(ENABLE_BULK_IMAGE_MATCH_BY_PRODUCT_NAME_260728) {
            staging { singleValue { true } }
            production { singleValue { true } }
        }

        setting(ENABLE_SHELF_LIFE_BULK_COLUMN_261021) {
            staging { singleValue { true } }
            production { singleValue { true } }
            prerelease { singleValue { true } }
        }

        setting(BULK_PRODUCT_EDITOR_ENABLED_CURRENCIES_220324) {
            staging {
                singleValue {
                    BULK_PRODUCT_EDITOR_ENABLED_CURRENCIES
                }
            }
            production {
                singleValue {
                    BULK_PRODUCT_EDITOR_ENABLED_CURRENCIES
                }
            }
        }

        setting(ATTRIBUTE_COLUMN_IDENTIFIER_TO_ATTRIBUTE_TOKEN_V2) {
            staging {
                singleValue {
                    STAGING_ATTRIBUTE_MAP.mapKeys { it.key.value }
                }
            }
            production {
                singleValue {
                    PRODUCTION_ATTRIBUTE_MAP.mapKeys { it.key.value }
                }
            }
        }

        setting(BPO_MAX_CATALOG_UPDATE_REQUISITION_CAPACITY) {
            staging {
                singleValue { 100L }
            }
            production {
                singleValue { 200L }
            }
        }

        setting(ENABLE_SPLIT_BULK_IMPORT_JOBS_260911) {
            productionAndStaging { singleValue { true } }
        }

        setting(HIDE_ASSISTED_CATALOG_FOR_LOW_POTENTIAL_BRANDS_260826) {
            staging { singleValue { true } }
            production { singleValue { true } }
            prerelease { singleValue { true } }
        }

        setting(LOW_POTENTIAL_ASSISTED_CATALOG_MIN_BRAND_AGE_DAYS) {
            productionAndStaging { singleValue { 30 } }
        }

        setting(ENABLE_WORKATO_BULK_IMPORTS_260827) {
            staging { singleValue { true } }
            prerelease { singleValue { true } }
            production { singleValue { false } }
        }

        setting(WORKATO_CONTENT_UPDATE_CLAIM_TIMEOUT_HOURS) {
            productionAndStaging { singleValue { 6 } }
        }

        setting(BULK_IMPORT_IMAGE_DOWNLOAD_READ_TIMEOUT) {
            productionAndStaging { singleValue { DEFAULT_BULK_IMPORT_IMAGE_DOWNLOAD_READ_TIMEOUT } }
        }

        setting(ENABLE_BULK_PRODUCT_EXPORT_RUNS_261204) {
            staging { singleValue { true } }
            production {
                segments {
                    testSegment("override-enabled") { directValue { true } }
                    default { directValue { false } }
                }
            }
        }
    }

    companion object {
        /**
         * This is visible so that tests can ensure all the columns configured in production can be generated
         * and parsed correctly.
         */
        @VisibleForTesting
        internal val PRODUCTION_ATTRIBUTE_MAP = mapOf<ProductColumnIdentifier, Token<TAXONOMY_ATTRIBUTE>>(
            ProductColumnIdentifier.PRIMARY_OCCASION to "ta_dojyqw5qp9".toToken(),
            ProductColumnIdentifier.SECONDARY_OCCASION to "ta_dojyqw5qp9".toToken(),
            ProductColumnIdentifier.OCCASION to "ta_dojyqw5qp9".toToken(),
            ProductColumnIdentifier.PRIMARY_AESTHETIC to "ta_3kib53vzn1".toToken(),
            ProductColumnIdentifier.SECONDARY_AESTHETIC to "ta_3kib53vzn1".toToken(),
            ProductColumnIdentifier.AESTHETIC to "ta_3kib53vzn1".toToken(),
            ProductColumnIdentifier.PRIMARY_FIT to "ta_1reed643ta".toToken(),
            ProductColumnIdentifier.SECONDARY_FIT to "ta_1reed643ta".toToken(),
            ProductColumnIdentifier.FIT to "ta_1reed643ta".toToken(),
            ProductColumnIdentifier.CARE_INSTRUCTIONS to "ta_cp69v8n3t0".toToken(),
            ProductColumnIdentifier.SEASON to "ta_mh765kq3d2".toToken(),
            ProductColumnIdentifier.DIET_V2 to "ta_krd54qn8sc".toToken(),
            ProductColumnIdentifier.PRODUCTION_V2 to "ta_uapf6s59tt".toToken(),
            ProductColumnIdentifier.STORAGE_V2 to "ta_vvt8apqmsc".toToken(),
            ProductColumnIdentifier.SHELF_LIFE_V2 to "ta_rkbjmgdj27".toToken(),
            ProductColumnIdentifier.ALLERGENS_V2 to "ta_fqxd67gtey".toToken(),
            ProductColumnIdentifier.COLOR to "ta_z5tvvepk7d".toToken(),
            ProductColumnIdentifier.THEME to "ta_zb5qh64ztn".toToken(),
            ProductColumnIdentifier.MATERIAL to "ta_277y77wygr".toToken(),
            ProductColumnIdentifier.STONE_TYPE to "ta_qqwuc6wb4z".toToken(),
            ProductColumnIdentifier.STYLE to "ta_27dcde5a3u".toToken(),
            ProductColumnIdentifier.IS_SET to "ta_wvsecq9gje".toToken(),
            ProductColumnIdentifier.BEAUTY_CONCERNS to "ta_5k5ju8jfbd".toToken(),
            ProductColumnIdentifier.SIZE to "ta_yxxxbhwe2r".toToken(),
            ProductColumnIdentifier.INGREDIENT_PREFERENCES to "ta_9mbhs6c6p8".toToken(),
            ProductColumnIdentifier.FORMULATION_TYPE to "ta_7jetcbgav3".toToken(),
            ProductColumnIdentifier.FACE_MASK_TYPE to "ta_dfxregvbnn".toToken(),
            ProductColumnIdentifier.FRAGRANCE_NOTES to "ta_v6rkz6y2ep".toToken(),
            ProductColumnIdentifier.FRAGRANCE_FAMILY to "ta_32j9kq9y55".toToken(),
            ProductColumnIdentifier.MAKEUP_FINISH to "ta_atykuerbbk".toToken(),
            ProductColumnIdentifier.ALCOHOL_BY_VOLUME_V2 to "ta_vgquuqm6x2".toToken(),
            ProductColumnIdentifier.PRODUCT_LANGUAGE to "ta_bv3sjaea93".toToken(),
            ProductColumnIdentifier.PRODUCT_PACKAGING to "ta_baxdm2u5rt".toToken(),
            ProductColumnIdentifier.PRODUCT_PRODUCTION to "ta_f257wxqgrg".toToken(),
            ProductColumnIdentifier.PRODUCT_MATERIALS to "ta_6ec4z54zt3".toToken(),
        )

        @VisibleForTesting
        internal val STAGING_ATTRIBUTE_MAP = mapOf<ProductColumnIdentifier, Token<TAXONOMY_ATTRIBUTE>>(
            ProductColumnIdentifier.PRIMARY_OCCASION to "ta_7b3jie31fv".toToken(),
            ProductColumnIdentifier.SECONDARY_OCCASION to "ta_7b3jie31fv".toToken(),
            ProductColumnIdentifier.OCCASION to "ta_7b3jie31fv".toToken(),
            ProductColumnIdentifier.PRIMARY_AESTHETIC to "ta_988kczl3yh".toToken(),
            ProductColumnIdentifier.SECONDARY_AESTHETIC to "ta_988kczl3yh".toToken(),
            ProductColumnIdentifier.AESTHETIC to "ta_988kczl3yh".toToken(),
            ProductColumnIdentifier.PRIMARY_FIT to "ta_3661niv0yf".toToken(),
            ProductColumnIdentifier.SECONDARY_FIT to "ta_3661niv0yf".toToken(),
            ProductColumnIdentifier.FIT to "ta_3661niv0yf".toToken(),
            ProductColumnIdentifier.CARE_INSTRUCTIONS to "ta_5419e5r2dz".toToken(),
            ProductColumnIdentifier.SEASON to "ta_35nnalfzzu".toToken(),
            ProductColumnIdentifier.DIET_V2 to "ta_dmpvvkftyb".toToken(),
            ProductColumnIdentifier.PRODUCTION_V2 to "ta_x8pu6dj23k".toToken(),
            ProductColumnIdentifier.STORAGE_V2 to "ta_d6cwccjbtz".toToken(),
            ProductColumnIdentifier.SHELF_LIFE_V2 to "ta_7dmkxz4d7y".toToken(),
            ProductColumnIdentifier.ALLERGENS_V2 to "ta_qjhekva52h".toToken(),
            ProductColumnIdentifier.COLOR to "ta_7wcyc4wvh8".toToken(),
            ProductColumnIdentifier.THEME to "ta_h969p4rfrj".toToken(),
            ProductColumnIdentifier.MATERIAL to "ta_thkujbqnzt".toToken(),
            ProductColumnIdentifier.STONE_TYPE to "ta_rd5ek3r7xr".toToken(),
            ProductColumnIdentifier.STYLE to "ta_u7bx22jycd".toToken(),
            ProductColumnIdentifier.IS_SET to "ta_tfzfzgytd8".toToken(),
            ProductColumnIdentifier.BEAUTY_CONCERNS to "ta_76r3gqcuzt".toToken(),
            ProductColumnIdentifier.SIZE to "ta_c3jbnqjn79".toToken(),
            ProductColumnIdentifier.INGREDIENT_PREFERENCES to "ta_k8df2pywd8".toToken(),
            ProductColumnIdentifier.FORMULATION_TYPE to "ta_75wpzm8wgt".toToken(),
            ProductColumnIdentifier.FACE_MASK_TYPE to "ta_dqyqwt3a3p".toToken(),
            ProductColumnIdentifier.FRAGRANCE_NOTES to "ta_kncr4bvqgr".toToken(),
            ProductColumnIdentifier.FRAGRANCE_FAMILY to "ta_kqbzk2p45u".toToken(),
            ProductColumnIdentifier.MAKEUP_FINISH to "ta_39shng6tn3".toToken(),
            ProductColumnIdentifier.ALCOHOL_BY_VOLUME_V2 to "ta_jj4dxhg2x3".toToken(),
            ProductColumnIdentifier.PRODUCT_LANGUAGE to "ta_h6jyq76yh7".toToken(),
            ProductColumnIdentifier.PRODUCT_PACKAGING to "ta_xy9n2mputw".toToken(),
            ProductColumnIdentifier.PRODUCT_PRODUCTION to "ta_ffm4shcs5j".toToken(),
            ProductColumnIdentifier.PRODUCT_MATERIALS to "ta_ukdw8ua5jt".toToken(),
        )
    }
}
