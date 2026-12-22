package com.faire.product_based_collections

import com.faire.product_based_collections.ProductBasedCollectionSettings.ENABLE_BULK_ADD_PRODUCTS_TO_COLLECTIONS_261117
import com.faire.product_based_collections.ProductBasedCollectionSettings.ENABLE_HTTP_CACHE_BRAND_COLLECTIONS_METADATA_261119
import com.faire.product_based_collections.ProductBasedCollectionSettings.ENABLE_MULTIPLE_COLLECTION_FREE_DISPLAYS_260902
import com.faire.product_based_collections.ProductBasedCollectionSettings.ENABLE_RETAILER_COLLECTION_PAGINATION_260917
import com.faire.product_based_collections.ProductBasedCollectionSettings.LARGE_COLLECTION_PRODUCT_CACHE_THRESHOLD
import com.faire.product_based_collections.ProductBasedCollectionSettings.PRODUCT_BASED_COLLECTION_ITEMS_DEFAULT_PAGE_SIZE
import com.faire.settings.configuration.SettingConfigurationModule
import com.faire.settings.dsl.RolloutPattern
import com.faire.settings.dsl.partialBooleanRollout

internal object ProductBasedCollectionSettingConfigurationModule :
    SettingConfigurationModule(ProductBasedCollectionSettings) {
    override fun configureValues() {
        setting(ENABLE_MULTIPLE_COLLECTION_FREE_DISPLAYS_260902) {
            productionAndStaging { singleValue { true } }
        }

        setting(ENABLE_BULK_ADD_PRODUCTS_TO_COLLECTIONS_261117) {
            staging { singleValue { true } }
            production {
                segments {
                    default { directValue { false } }
                }
            }
        }

        setting(ENABLE_RETAILER_COLLECTION_PAGINATION_260917) {
            staging { singleValue { true } }
            production {
                segments {
                    testSegment { directValue { true } }
                    default {
                        partialBooleanRollout {
                            traffic = ONE_HUNDRED_PERCENT
                            rolloutStrategy(RolloutPattern.STANDARD)
                        }
                    }
                }
            }
        }

        setting(ENABLE_HTTP_CACHE_BRAND_COLLECTIONS_METADATA_261119) {
            staging {
                abTest(controlValue = false, treatmentValue = true) {
                    traffic = ZERO_PERCENT
                }
            }
            production {
                segments {
                    testSegment { directValue { true } }
                    default {
                        abTest(controlValue = false, treatmentValue = true) {
                            traffic = ZERO_PERCENT
                        }
                    }
                }
            }
        }

        setting(PRODUCT_BASED_COLLECTION_ITEMS_DEFAULT_PAGE_SIZE) {
            staging { singleValue { 5 } }
            production { singleValue { 50 } }
        }
        setting(LARGE_COLLECTION_PRODUCT_CACHE_THRESHOLD) {
            staging { singleValue { 200 } }
            production { singleValue { 20 } }
        }
    }
}
