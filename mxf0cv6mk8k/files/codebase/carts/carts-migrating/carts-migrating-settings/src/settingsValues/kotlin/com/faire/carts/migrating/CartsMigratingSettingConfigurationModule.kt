package com.faire.carts.migrating

import com.faire.address.Country
import com.faire.carts.migrating.CartsMigratingSetting.ENABLE_COMBINED_DTFS_UX_260727
import com.faire.carts.migrating.CartsMigratingSetting.ENABLE_SALES_TAX_CONSUMABLE_TOOLTIP_260305
import com.faire.carts.migrating.CartsMigratingSetting.SALES_TAX_CONSUMABLE_TOOLTIP_DAYS_AFTER_SIGNUP
import com.faire.carts.migrating.CartsMigratingSetting.SHADOW_READ_CHECKOUT_SUMMARY_FROM_CARTS_261130
import com.faire.proto.client.ClientVersion
import com.faire.proto.data.Version
import com.faire.proto.settings.AudienceCriteria
import com.faire.proto.settings.SettingConfiguration.TerminationReason.EXPERIMENT_CONCLUDED_TREATMENT
import com.faire.settings.configuration.SettingConfigurationModule

internal object CartsMigratingSettingConfigurationModule : SettingConfigurationModule(CartsMigratingSetting) {
    override fun configureValues() {
        setting(ENABLE_SALES_TAX_CONSUMABLE_TOOLTIP_260305) {
            staging { singleValue { true } }
            production { singleValue { true } }
        }

        setting(SALES_TAX_CONSUMABLE_TOOLTIP_DAYS_AFTER_SIGNUP) {
            staging { singleValue { 14L } }
            production { singleValue { 90L } }
        }

        setting(ENABLE_COMBINED_DTFS_UX_260727) {
            staging {
                segments {
                    testSegment("override-enabled") { directValue { true } }
                    testSegment("override-disabled") { directValue { false } }
                    audience("upfront-dtfs-pilot-countries") {
                        criteria {
                            countries = mutableListOf(Country.ITA, Country.CHE, Country.DEU)
                        }
                        directValue { false }
                    }
                    default { directValue { true } }
                }
            }
            production {
                segments {
                    testSegment("testing") { directValue { true } }
                    audience("upfront-dtfs-pilot-countries") {
                        criteria {
                            countries = mutableListOf(Country.ITA, Country.CHE, Country.DEU)
                        }
                        directValue { false }
                    }
                    audience("supported-retailer-clients") {
                        criteria {
                            userType = AudienceCriteria.UserType.RETAILER
                            clients = mutableListOf(
                                webClient {},
                                iOSClient {
                                    app = ClientVersion.App.RETAILER
                                    minimum = Version(major = 26, minor = 33, patch = 0)
                                },
                                androidClient {
                                    app = ClientVersion.App.RETAILER
                                    minimum = Version(major = 26, minor = 33, patch = 0)
                                },
                            )
                        }
                        abTest(controlValue = false, treatmentValue = true) {
                            traffic = ONE_HUNDRED_PERCENT
                            treatmentRatio = ONE_HUNDRED_PERCENT
                            ending = EXPERIMENT_CONCLUDED_TREATMENT
                        }
                    }
                    default { directValue { false } }
                }
            }
        }

        setting(SHADOW_READ_CHECKOUT_SUMMARY_FROM_CARTS_261130) {
            staging { singleValue { true } }
            production { partialBooleanRollout { traffic = ZERO_PERCENT } }
        }
    }
}
