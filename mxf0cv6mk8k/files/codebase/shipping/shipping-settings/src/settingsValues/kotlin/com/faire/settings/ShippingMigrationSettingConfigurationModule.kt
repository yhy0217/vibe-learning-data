package com.faire.settings

import com.faire.proto.settings.SettingConfiguration.TerminationReason.EXPERIMENT_CONCLUDED_TREATMENT
import com.faire.settings.ShippingMigrationSetting.MAIN_SHIPPING_READ_ENFORCEMENT_ENABLED
import com.faire.settings.ShippingMigrationSetting.MAIN_SHIPPING_READ_ENFORCEMENT_RECORDS_AS_ERROR
import com.faire.settings.ShippingMigrationSetting.MAIN_SHIPPING_SHADOW_READS_ENABLED
import com.faire.settings.ShippingMigrationSetting.MAIN_SHIPPING_WRITE_ENFORCEMENT_ENABLED
import com.faire.settings.ShippingMigrationSetting.SCHEDULED_PICKUP_SHIPPING_KEY_RESOLUTION_PROBE_ENABLED
import com.faire.settings.ShippingMigrationSetting.SCHEDULED_PICKUP_SHIPPING_READ_ENFORCEMENT_ENABLED
import com.faire.settings.ShippingMigrationSetting.SCHEDULED_PICKUP_SHIPPING_READ_ENFORCEMENT_RECORDS_AS_ERROR
import com.faire.settings.ShippingMigrationSetting.SCHEDULED_PICKUP_SHIPPING_SHADOW_READS_ENABLED
import com.faire.settings.ShippingMigrationSetting.SCHEDULED_PICKUP_SHIPPING_UNKEYED_LOOKUP_USE_CRDB
import com.faire.settings.ShippingMigrationSetting.SCHEDULED_PICKUP_SHIPPING_USE_CRDB_261028
import com.faire.settings.ShippingMigrationSetting.SCHEDULED_PICKUP_SHIPPING_WRITE_ENFORCEMENT_ENABLED
import com.faire.settings.ShippingMigrationSetting.SHIPPING_ROUTING_KEY_CRDB_PROBE_FAILURE_WARNINGS_ENABLED
import com.faire.settings.ShippingMigrationSetting.THIRD_PARTY_BILLING_SHIPPING_KEY_RESOLUTION_PROBE_ENABLED
import com.faire.settings.ShippingMigrationSetting.THIRD_PARTY_BILLING_SHIPPING_READ_ENFORCEMENT_ENABLED
import com.faire.settings.ShippingMigrationSetting.THIRD_PARTY_BILLING_SHIPPING_READ_ENFORCEMENT_RECORDS_AS_ERROR
import com.faire.settings.ShippingMigrationSetting.THIRD_PARTY_BILLING_SHIPPING_SHADOW_READS_ENABLED
import com.faire.settings.ShippingMigrationSetting.THIRD_PARTY_BILLING_SHIPPING_UNKEYED_LOOKUP_USE_CRDB
import com.faire.settings.ShippingMigrationSetting.THIRD_PARTY_BILLING_SHIPPING_USE_CRDB
import com.faire.settings.ShippingMigrationSetting.THIRD_PARTY_BILLING_SHIPPING_WRITE_ENFORCEMENT_ENABLED
import com.faire.settings.configuration.SettingConfigurationModule
import com.faire.settings.dsl.RolloutPattern

/**
 * Per-family CRDB cutover experiments (`*_USE_CRDB`) stay pinned to `false` in production for
 * Phase 0; they are flipped to gradual rollout per family, starting in staging and prerelease,
 * as Phase 1+ wires ingresses to call `applyDatabaseRouting`. Read/write enforcement is enabled
 * everywhere for all families after staging soak. Each `*_WRITE_ENFORCEMENT_ENABLED` is an
 * explicit kill switch.
 */
internal class ShippingMigrationSettingConfigurationModule : SettingConfigurationModule(ShippingMigrationSetting) {
    override fun configureValues() {
        // Per-family CRDB cutover experiments: rolled out per identifier via experiment traffic.
        // Each family's *_KEY_RESOLUTION_PROBE_ENABLED must be on wherever its rollout is non-zero.

        setting(MAIN_SHIPPING_WRITE_ENFORCEMENT_ENABLED) {
            staging { singleValue { true } }
            production { singleValue { true } }
        }

        setting(MAIN_SHIPPING_READ_ENFORCEMENT_ENABLED) {
            staging { singleValue { true } }
            production { singleValue { true } }
        }

        setting(MAIN_SHIPPING_READ_ENFORCEMENT_RECORDS_AS_ERROR) {
            staging { singleValue { true } }
            production { singleValue { true } }
        }

        setting(MAIN_SHIPPING_SHADOW_READS_ENABLED) {
            staging { singleValue { true } }
            production { singleValue { true } }
        }

        setting(THIRD_PARTY_BILLING_SHIPPING_USE_CRDB) {
            staging { singleValue { false } }
            prerelease { singleValue { false } }
            production { singleValue { false } }
        }

        setting(THIRD_PARTY_BILLING_SHIPPING_WRITE_ENFORCEMENT_ENABLED) {
            staging { singleValue { false } }
            production { singleValue { false } }
        }

        setting(THIRD_PARTY_BILLING_SHIPPING_READ_ENFORCEMENT_ENABLED) {
            staging { singleValue { false } }
            production { singleValue { false } }
        }

        setting(THIRD_PARTY_BILLING_SHIPPING_READ_ENFORCEMENT_RECORDS_AS_ERROR) {
            staging { singleValue { false } }
            production { singleValue { false } }
        }

        setting(THIRD_PARTY_BILLING_SHIPPING_UNKEYED_LOOKUP_USE_CRDB) {
            staging { singleValue { false } }
            production { singleValue { false } }
        }

        setting(THIRD_PARTY_BILLING_SHIPPING_SHADOW_READS_ENABLED) {
            staging { singleValue { false } }
            production { singleValue { false } }
        }

        setting(SCHEDULED_PICKUP_SHIPPING_USE_CRDB_261028) {
            staging {
                abTest(controlValue = false, treatmentValue = true) {
                    traffic = ONE_HUNDRED_PERCENT
                    treatmentRatio = ONE_HUNDRED_PERCENT
                    ending = EXPERIMENT_CONCLUDED_TREATMENT
                }
            }
            prerelease {
                abTest(controlValue = false, treatmentValue = true) {
                    traffic = ONE_HUNDRED_PERCENT
                    treatmentRatio = ONE_HUNDRED_PERCENT
                    ending = EXPERIMENT_CONCLUDED_TREATMENT
                }
            }
            production {
                abTest(controlValue = false, treatmentValue = true) {
                    traffic = ONE_HUNDRED_PERCENT
                    treatmentRatio = ONE_HUNDRED_PERCENT
                    ending = EXPERIMENT_CONCLUDED_TREATMENT
                    rolloutStrategy(RolloutPattern.STANDARD)
                }
            }
        }

        setting(SCHEDULED_PICKUP_SHIPPING_WRITE_ENFORCEMENT_ENABLED) {
            staging { singleValue { true } }
            production { singleValue { true } }
        }

        setting(SCHEDULED_PICKUP_SHIPPING_READ_ENFORCEMENT_ENABLED) {
            staging { singleValue { true } }
            production { singleValue { true } }
        }

        setting(SCHEDULED_PICKUP_SHIPPING_READ_ENFORCEMENT_RECORDS_AS_ERROR) {
            staging { singleValue { false } }
            production { singleValue { false } }
        }

        setting(SCHEDULED_PICKUP_SHIPPING_UNKEYED_LOOKUP_USE_CRDB) {
            staging { singleValue { true } }
            production { singleValue { true } }
        }

        setting(SCHEDULED_PICKUP_SHIPPING_SHADOW_READS_ENABLED) {
            staging { singleValue { true } }
            production { singleValue { true } }
        }

        setting(SHIPPING_ROUTING_KEY_CRDB_PROBE_FAILURE_WARNINGS_ENABLED) {
            staging { singleValue { false } }
            production { singleValue { false } }
        }

        // Per-family CRDB key-resolution probe gates: keep OFF in an environment until that
        // family's CRDB tables are provisioned there and ready to be probed ahead of routing.
        setting(THIRD_PARTY_BILLING_SHIPPING_KEY_RESOLUTION_PROBE_ENABLED) {
            staging { singleValue { false } }
            prerelease { singleValue { false } }
            production { singleValue { false } }
        }

        setting(SCHEDULED_PICKUP_SHIPPING_KEY_RESOLUTION_PROBE_ENABLED) {
            staging { singleValue { true } }
            prerelease { singleValue { true } }
            production { singleValue { true } }
        }
    }
}
