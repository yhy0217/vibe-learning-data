package com.faire.brand.pricing

import com.faire.product.PricingSetting
import com.faire.product.PricingSetting.PRICING_EDITOR_PAGE_SIZE_220105
import com.faire.product.PricingSetting.PRICING_PARITY_REMINDER_DELAY_220928
import com.faire.product.PricingSetting.PRICING_PARITY_REPORTS_SLACK_CHANNEL
import com.faire.product.PricingSetting.PRICING_PARITY_RESOLUTION_DELIST_INTERVAL_DAYS_220727
import com.faire.product.PricingSetting.PRICING_PARITY_RESOLUTION_DELIST_RANDOM_ADDON_DAYS_230517
import com.faire.product.PricingSetting.PRICING_PARITY_WHOLESALE_PRICE_CHANGE_REMINDER_LIMIT_BPS
import com.faire.product.PricingSetting.PRICING_REVIEW_GRACE_PERIOD_IN_MINUTES_221116
import com.faire.product.PricingSetting.PRICING_REVIEW_PRODUCTS_BULK_SIZE_221117
import com.faire.product.PricingSetting.PRICING_REVIEW_PRODUCTS_IN_DIRECT_AUDIT_SELECTED_FOR_QA_PERCENTAGE
import com.faire.product.PricingSetting.PRICING_REVIEW_PRODUCTS_SELECTED_FOR_QA_PERCENTAGE_221128
import com.faire.product.PricingSetting.VIOLATION_THRESHOLD_BPS_TO_TRIGGER_REVIEW_OF_SECOND_BATCH
import com.faire.settings.configuration.SettingConfigurationModule

internal object PricingSettingConfigurationModule :
    SettingConfigurationModule(PricingSetting) {
    override fun configureValues() {
        setting(PRICING_PARITY_RESOLUTION_DELIST_RANDOM_ADDON_DAYS_230517) {
            productionAndStaging { singleValue { 1 } }
        }

        setting(PRICING_EDITOR_PAGE_SIZE_220105) {
            staging { singleValue { 500 } }
            production { singleValue { 500 } }
        }

        setting(PRICING_PARITY_REMINDER_DELAY_220928) {
            staging { singleValue { 7 } }
            production { singleValue { 7 } }
        }

        setting(PRICING_PARITY_REPORTS_SLACK_CHANNEL) {
            staging { singleValue { "#pricing-parity-reports" } }
            production { singleValue { "#pricing-parity-reports" } }
        }

        setting(PRICING_PARITY_RESOLUTION_DELIST_INTERVAL_DAYS_220727) {
            staging {
                segments {
                    testSegment("8 Days") { directValue = 8 }
                    testSegment("1 Day") { directValue = 1 }
                    testSegment("0 Days") { directValue = 0 }
                    default { directValue = 8 }
                }
            }
            production { singleValue { 8 } }
        }

        setting(PRICING_PARITY_WHOLESALE_PRICE_CHANGE_REMINDER_LIMIT_BPS) {
            staging { singleValue { 500 } }
            production { singleValue { 500 } }
        }

        setting(PRICING_REVIEW_GRACE_PERIOD_IN_MINUTES_221116) {
            staging { singleValue { 5 } }
            production { singleValue { 60 } }
        }

        setting(PRICING_REVIEW_PRODUCTS_BULK_SIZE_221117) {
            staging { singleValue { 10 } }
            production { singleValue { 10 } }
        }

        setting(PRICING_REVIEW_PRODUCTS_SELECTED_FOR_QA_PERCENTAGE_221128) {
            productionAndStaging { singleValue { 10.0 } }
        }

        setting(PRICING_REVIEW_PRODUCTS_IN_DIRECT_AUDIT_SELECTED_FOR_QA_PERCENTAGE) {
            staging { singleValue { 10.0 } }
            production { singleValue { 20.0 } }
        }

        setting(VIOLATION_THRESHOLD_BPS_TO_TRIGGER_REVIEW_OF_SECOND_BATCH) {
            productionAndStaging { singleValue { 500 } }
        }
    }
}
