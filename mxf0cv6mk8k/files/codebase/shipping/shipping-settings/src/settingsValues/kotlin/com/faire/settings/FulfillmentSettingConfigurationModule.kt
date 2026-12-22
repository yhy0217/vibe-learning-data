package com.faire.settings

import com.faire.settings.FulfillmentSetting.DISABLE_SHIPBOB_BARCODE_SYNC_260410
import com.faire.settings.FulfillmentSetting.DISABLE_SHIPBOB_TESTER_BARCODE_SYNC_260817
import com.faire.settings.FulfillmentSetting.ENABLE_FBF_BUNDLE_INVENTORY_SYNC_260622
import com.faire.settings.FulfillmentSetting.ENABLE_FBF_INVENTORY_SYNC_IN_FLIGHT_FORMULA_261117
import com.faire.settings.FulfillmentSetting.ENABLE_FBF_SKIP_BUNDLE_INVENTORY_SYNC_260620
import com.faire.settings.FulfillmentSetting.ENABLE_SHIPBOB_AI_CUSTOMS_DESCRIPTION_SUMMARIZATION_260402
import com.faire.settings.FulfillmentSetting.ENABLE_SHIPBOB_BATCH_TRANSACTIONS_QUERY_260820
import com.faire.settings.FulfillmentSetting.ENABLE_SHIPBOB_SHIPMENT_PUSH_261112
import com.faire.settings.FulfillmentSetting.ENABLE_SHIPBOB_WEBHOOK_SAVES_BOXES_FOR_BATCHES_261202
import com.faire.settings.FulfillmentSetting.ENABLE_SHIPBOB_WEBHOOK_SAVES_BOXES_FOR_BRANDS_261202
import com.faire.settings.FulfillmentSetting.ENABLE_SHIPPING_PRODUCT_REPLICATION_261202
import com.faire.settings.FulfillmentSetting.FBF_TOKEN_REFRESH_THRESHOLD_DAYS
import com.faire.settings.FulfillmentSetting.FULFILLMENT_ENQUEUE_PUSH_PRODUCTS_BATCH_SIZE
import com.faire.settings.FulfillmentSetting.SHIPBOB_DEFAULT_INBOUND_FULFILLMENT_CENTER_ID
import com.faire.settings.FulfillmentSetting.SHIPBOB_PARENT_CHANNEL_ID
import com.faire.settings.FulfillmentSetting.SHIPBOB_SOCKET_LONG_TIMEOUT_MS
import com.faire.settings.FulfillmentSetting.SHIPBOB_SOCKET_TIMEOUT_MS
import com.faire.settings.FulfillmentSetting.SHIPBOB_STUCK_ORDER_MINIMUM_AGE_HOURS
import com.faire.settings.configuration.SettingConfigurationModule

internal class FulfillmentSettingConfigurationModule : SettingConfigurationModule(FulfillmentSetting) {
    override fun configureValues() {
        setting(FULFILLMENT_ENQUEUE_PUSH_PRODUCTS_BATCH_SIZE) {
            productionAndStaging { singleValue { 25 } }
        }

        setting(FBF_TOKEN_REFRESH_THRESHOLD_DAYS) {
            productionAndStaging { singleValue { 10 } }
        }

        setting(ENABLE_SHIPBOB_AI_CUSTOMS_DESCRIPTION_SUMMARIZATION_260402) {
            staging {
                segments {
                    testSegment("overrideAsTrue") {
                        directValue = true
                    }
                    default {
                        directValue = false
                    }
                }
            }
            production {
                segments {
                    testSegment("overrideAsTrue") {
                        directValue = true
                    }
                    default {
                        directValue = false
                    }
                }
            }
        }

        setting(DISABLE_SHIPBOB_BARCODE_SYNC_260410) {
            staging {
                segments {
                    testSegment("overrideAsTrue") {
                        directValue = true
                    }
                    default {
                        directValue = false
                    }
                }
            }
            production {
                segments {
                    testSegment("overrideAsTrue") {
                        directValue = true
                    }
                    default {
                        directValue = false
                    }
                }
            }
        }

        setting(DISABLE_SHIPBOB_TESTER_BARCODE_SYNC_260817) {
            staging {
                segments {
                    testSegment("overrideAsFalse") {
                        directValue = false
                    }
                    default {
                        directValue = true
                    }
                }
            }
            production {
                segments {
                    testSegment("overrideAsFalse") {
                        directValue = false
                    }
                    default {
                        directValue = true
                    }
                }
            }
        }

        setting(ENABLE_FBF_SKIP_BUNDLE_INVENTORY_SYNC_260620) {
            staging {
                segments {
                    testSegment("overrideAsFalse") {
                        directValue = false
                    }
                    default {
                        directValue = true
                    }
                }
            }
            production {
                segments {
                    testSegment("overrideAsTrue") {
                        directValue = true
                    }
                    default {
                        directValue = false
                    }
                }
            }
        }

        setting(ENABLE_SHIPBOB_BATCH_TRANSACTIONS_QUERY_260820) {
            staging { singleValue { true } }
            production { singleValue { true } }
        }

        setting(ENABLE_SHIPBOB_SHIPMENT_PUSH_261112) {
            productionAndStaging { singleValue { true } }
        }

        setting(ENABLE_SHIPBOB_WEBHOOK_SAVES_BOXES_FOR_BRANDS_261202) {
            staging {
                segments {
                    testSegment("overrideAsFalse") {
                        directValue = false
                    }
                    default {
                        directValue = true
                    }
                }
            }
            prerelease {
                segments {
                    testSegment("overrideAsFalse") {
                        directValue = false
                    }
                    default {
                        directValue = true
                    }
                }
            }
            production {
                segments {
                    testSegment("overrideAsTrue") {
                        directValue = true
                    }
                    testSegment("overrideAsFalse") {
                        directValue = false
                    }
                    default {
                        partialRollout(controlValue = false, treatmentValue = true) {
                            traffic = ONE_HUNDRED_PERCENT
                        }
                    }
                }
            }
        }

        setting(ENABLE_SHIPBOB_WEBHOOK_SAVES_BOXES_FOR_BATCHES_261202) {
            staging { singleValue { true } }
            prerelease { singleValue { true } }
            production { singleValue { true } }
        }

        setting(SHIPBOB_SOCKET_TIMEOUT_MS) {
            productionAndStaging { singleValue { 20_000L } }
        }

        setting(SHIPBOB_SOCKET_LONG_TIMEOUT_MS) {
            productionAndStaging { singleValue { 60_000L } }
        }

        setting(SHIPBOB_STUCK_ORDER_MINIMUM_AGE_HOURS) {
            productionAndStaging { singleValue { 48 } }
        }

        setting(SHIPBOB_PARENT_CHANNEL_ID) {
            staging { singleValue { 117147L } }
            prerelease { singleValue { 117147L } }
            production { singleValue { 347441L } }
        }

        setting(ENABLE_FBF_BUNDLE_INVENTORY_SYNC_260622) {
            staging {
                segments {
                    testSegment("overrideAsFalse") {
                        directValue = false
                    }
                    default {
                        directValue = true
                    }
                }
            }
            production {
                segments {
                    testSegment("overrideAsTrue") {
                        directValue = true
                    }
                    default {
                        directValue = false
                    }
                }
            }
        }

        setting(SHIPBOB_DEFAULT_INBOUND_FULFILLMENT_CENTER_ID) {
            staging { singleValue { "81" } }
            prerelease { singleValue { "81" } }
            production { singleValue { "319" } }
        }

        setting(ENABLE_FBF_INVENTORY_SYNC_IN_FLIGHT_FORMULA_261117) {
            staging {
                segments {
                    testSegment("overrideAsTrue") {
                        directValue = true
                    }
                    default {
                        directValue = false
                    }
                }
            }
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

        setting(ENABLE_SHIPPING_PRODUCT_REPLICATION_261202) {
            staging {
                segments {
                    testSegment("overrideAsTrue") {
                        directValue = true
                    }
                    default {
                        directValue = false
                    }
                }
            }
            production {
                segments {
                    testSegment("overrideAsTrue") {
                        directValue = true
                    }
                    default {
                        directValue = false
                    }
                }
            }
        }
    }
}
