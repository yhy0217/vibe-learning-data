package com.faire.shipments

import com.faire.address.Country
import com.faire.proto.client.ClientVersion
import com.faire.proto.data.PayoutTermEnum.PayoutTerm.ACH_NET30
import com.faire.proto.data.PayoutTermEnum.PayoutTerm.ACH_NET60
import com.faire.proto.data.PayoutTermEnum.PayoutTerm.ACH_NEXT_DAY
import com.faire.proto.data.PayoutTermEnum.PayoutTerm.CREDIT_CARD
import com.faire.proto.data.Version
import com.faire.proto.settings.AudienceCriteria.UserType.RETAILER
import com.faire.proto.settings.SettingConfiguration.TerminationReason.EXPERIMENT_CONCLUDED_TREATMENT
import com.faire.proto.shipping.api.BrandShippingAutoReimbursementPolicyExpansionCohortResolution.Resolution.AFTER_EFFECTIVE_DATE
import com.faire.proto.shipping.api.BrandShippingAutoReimbursementPolicyExpansionCohortResolution.Resolution.BEFORE_EFFECTIVE_DATE
import com.faire.proto.shipping.api.BrandShippingAutoReimbursementPolicyExpansionCohortResolution.Resolution.RESOLVE_BY_ACTIVATION_DATE
import com.faire.settings.ShipmentSetting
import com.faire.settings.ShipmentSetting.ABANDON_SHIPMENTS_AFTER_DAYS
import com.faire.settings.ShipmentSetting.AUTO_REIMBURSEMENT_AUTO_ENROLL_260901
import com.faire.settings.ShipmentSetting.AUTO_REIMBURSEMENT_POLICY_EXPANSION_COHORT_RESOLUTION
import com.faire.settings.ShipmentSetting.AUTO_REIMBURSEMENT_POLICY_EXPANSION_UX_260925
import com.faire.settings.ShipmentSetting.BUY_AND_CREATE_RETURN_SHIPMENTS_TIMEOUT_SECONDS
import com.faire.settings.ShipmentSetting.ENABLE_DIRECT_CARRIER_TRACKING_URLS_260827
import com.faire.settings.ShipmentSetting.ENABLE_FEDEX_PICKUP_AVAILABILITIES_261204
import com.faire.settings.ShipmentSetting.ENABLE_SHIPPING_RATES_DATA_COLLECTION
import com.faire.settings.ShipmentSetting.FREE_DUTIES_PROMO_USE_DDP_FLOW_AUDIENCE_V2
import com.faire.settings.ShipmentSetting.MINIMUM_CUSTOMS_VALUE_FOR_CURRENCY
import com.faire.settings.ShipmentSetting.SHIPMENT_ISSUE_ALERTS_DISPLAY_ENABLED_260310
import com.faire.settings.ShipmentSetting.SHIPMENT_ISSUE_ALERTS_DISPLAY_ENABLED_V2_260413
import com.faire.settings.ShipmentSetting.SHIPMENT_ISSUE_DETECT_ENABLED_260310
import com.faire.settings.ShipmentSetting.THIRD_PARTY_BILLING_ORDER_TO_SHIPPED_STATE_DELAYED_HOURS_BY_PAYOUT_TERM
import com.faire.settings.ShipmentSetting.THIRD_PARTY_BILLING_ORDER_TO_SHIPPING_STATE_DELAYED_HOURS
import com.faire.settings.ShipmentSetting.THIRD_PARTY_BILLING_SUNSET_260805
import com.faire.settings.ShipmentSetting.THIRD_PARTY_BILLING_SUNSET_BANNER_260813
import com.faire.settings.ShipmentSetting.UPDATE_SHIPMENT_TASK_BATCH_SIZE_220829
import com.faire.settings.ShipmentSetting.UPS_LEAD_TN_SFTP_INPUT_UPLOAD_DELAY_HOURS
import com.faire.settings.ShipmentSetting.USE_SHIPPING_SERVICE_FOR_SET_SEND_REMINDERS_260514
import com.faire.settings.configuration.SettingConfigurationModule

internal object ShipmentSettingConfigurationModule : SettingConfigurationModule(ShipmentSetting) {
    override fun configureValues() {
        setting(ENABLE_SHIPPING_RATES_DATA_COLLECTION) {
            staging { singleValue { false } }
            production { singleValue { false } }
        }

        setting(FREE_DUTIES_PROMO_USE_DDP_FLOW_AUDIENCE_V2) {
            staging {
                segments {
                    country(Country.USA, "USA") {
                        directValue = true
                    }
                    audience("control") {
                        directValue = false
                    }
                }
            }
            production {
                segments {
                    country(Country.USA, "USA") {
                        directValue = true
                    }
                    audience("control") {
                        directValue = false
                    }
                }
            }
        }

        setting(MINIMUM_CUSTOMS_VALUE_FOR_CURRENCY) {
            productionAndStaging { singleValue { 100 } }
        }

        setting(UPDATE_SHIPMENT_TASK_BATCH_SIZE_220829) {
            productionAndStaging { singleValue { 200 } }
        }

        setting(ABANDON_SHIPMENTS_AFTER_DAYS) {
            productionAndStaging { singleValue { 90 } }
        }

        setting(THIRD_PARTY_BILLING_ORDER_TO_SHIPPING_STATE_DELAYED_HOURS) {
            productionAndStaging { singleValue { 23 } }
        }

        setting(THIRD_PARTY_BILLING_ORDER_TO_SHIPPED_STATE_DELAYED_HOURS_BY_PAYOUT_TERM) {
            productionAndStaging {
                singleValue {
                    mapOf(
                        ACH_NEXT_DAY to 23,
                        CREDIT_CARD to 23,
                        ACH_NET30 to 72,
                        ACH_NET60 to 72,
                    )
                }
            }
        }

        setting(ENABLE_DIRECT_CARRIER_TRACKING_URLS_260827) {
            staging { singleValue { true } }
            production { singleValue { true } }
        }

        setting(SHIPMENT_ISSUE_DETECT_ENABLED_260310) {
            staging { singleValue { true } }
            production { singleValue { true } }
        }

        setting(SHIPMENT_ISSUE_ALERTS_DISPLAY_ENABLED_260310) {
            staging { singleValue { true } }
            production {
                segments {
                    default { directValue { false } }
                }
            }
        }

        setting(SHIPMENT_ISSUE_ALERTS_DISPLAY_ENABLED_V2_260413) {
            staging { singleValue { true } }
            production {
                segments {
                    audience("nativeMobile≥26.15.0 web") {
                        criteria {
                            userType = RETAILER
                            clients = mutableListOf(
                                webClient {
                                },
                                androidClient {
                                    app = ClientVersion.App.RETAILER
                                    minimum = Version(major = 26, minor = 15, patch = 0)
                                },
                                iOSClient {
                                    app = ClientVersion.App.RETAILER
                                    minimum = Version(major = 26, minor = 15, patch = 0)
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

        setting(THIRD_PARTY_BILLING_SUNSET_BANNER_260813) {
            staging {
                segments {
                    testSegment("override-enabled") { directValue { true } }
                    default { directValue { false } }
                }
            }
            production {
                segments {
                    testSegment("override-enabled") { directValue { true } }
                    default { directValue { false } }
                }
            }
        }

        setting(THIRD_PARTY_BILLING_SUNSET_260805) {
            staging {
                segments {
                    testSegment("override-disabled") { directValue { false } }
                    testSegment("override-enabled") { directValue { true } }
                    default { directValue { true } }
                }
            }
            production {
                segments {
                    testSegment("override-disabled") { directValue { false } }
                    default { directValue { false } }
                }
            }
        }

        setting(AUTO_REIMBURSEMENT_POLICY_EXPANSION_UX_260925) {
            staging { singleValue { true } }
            production { singleValue { true } }
        }

        setting(AUTO_REIMBURSEMENT_POLICY_EXPANSION_COHORT_RESOLUTION) {
            staging {
                segments {
                    testSegment("override-before-effective-date") { directValue { BEFORE_EFFECTIVE_DATE } }
                    testSegment("override-after-effective-date") { directValue { AFTER_EFFECTIVE_DATE } }
                    default { directValue { RESOLVE_BY_ACTIVATION_DATE } }
                }
            }
            production {
                segments {
                    default { directValue { RESOLVE_BY_ACTIVATION_DATE } }
                }
            }
        }

        setting(AUTO_REIMBURSEMENT_AUTO_ENROLL_260901) {
            staging { singleValue { true } }
            production { singleValue { true } }
        }

        setting(ENABLE_FEDEX_PICKUP_AVAILABILITIES_261204) {
            staging { singleValue { false } }
            production { singleValue { false } }
        }

        setting(UPS_LEAD_TN_SFTP_INPUT_UPLOAD_DELAY_HOURS) {
            productionAndStaging { singleValue { 12 } }
        }

        setting(BUY_AND_CREATE_RETURN_SHIPMENTS_TIMEOUT_SECONDS) {
            productionAndStaging { singleValue { 60L } }
        }

        setting(USE_SHIPPING_SERVICE_FOR_SET_SEND_REMINDERS_260514) {
            productionAndStaging { singleValue { true } }
        }
    }
}
