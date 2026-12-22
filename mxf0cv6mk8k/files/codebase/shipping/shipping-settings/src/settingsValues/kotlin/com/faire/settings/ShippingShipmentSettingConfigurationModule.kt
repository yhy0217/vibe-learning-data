package com.faire.settings

import com.faire.core.money.moneyOf
import com.faire.proto.data.CountryGroup
import com.faire.proto.dhl.PickupWindowBounds
import com.faire.proto.settings.AudienceCriteria.UserType.BRAND
import com.faire.proto.shipping.ShipmentDocument
import com.faire.proto.shipping.api.ShipmentTracker.ShipmentTrackingCarrier
import com.faire.settings.ShippingShipmentSetting.BAD_WEIGHT_BANNER_THRESHOLDS_BPS
import com.faire.settings.ShippingShipmentSetting.CREATE_STAGING_SHIPPING_TRACKERS_FOR_TEST_CODES
import com.faire.settings.ShippingShipmentSetting.DTF_BILLING_ACCOUNTS_BY_DESTINATION
import com.faire.settings.ShippingShipmentSetting.EASYPOST_END_SHIPPER_PER_BRAND_ENABLED
import com.faire.settings.ShippingShipmentSetting.EASYPOST_SHIPPING_INSURANCE_CLAIM_FORM_LINK
import com.faire.settings.ShippingShipmentSetting.EASYPOST_SHIPPING_INSURANCE_TOS_LINK
import com.faire.settings.ShippingShipmentSetting.ENABLE_BRAND_PROVIDED_CARRIER_PROVIDER_RESOLUTION_261129
import com.faire.settings.ShippingShipmentSetting.ENABLE_XB_DOCUMENT_UPLOAD
import com.faire.settings.ShippingShipmentSetting.FEDEX_EUROPE_ACCOUNT_NUMBERS_BY_COUNTRY
import com.faire.settings.ShippingShipmentSetting.FRANCE_DHL_PICKUP_WINDOW_OVERRIDE
import com.faire.settings.ShippingShipmentSetting.HONOUR_COSTS_FINALIZED_TRANSITION_RESULT_261217
import com.faire.settings.ShippingShipmentSetting.MAX_INTERNATIONAL_SHIPPING_DUTIES_COST_CENTS_220406
import com.faire.settings.ShippingShipmentSetting.SOYO_THIRD_PARTY_TRACKING_URL_CARRIERS
import com.faire.settings.ShippingShipmentSetting.SWF_XB_DOCUMENT_UPLOAD_CARRIERS
import com.faire.settings.ShippingShipmentSetting.THIRD_PARTY_INTEGRATED_CARRIERS
import com.faire.settings.configuration.SettingConfigurationModule
import org.joda.money.CurrencyUnit

internal object ShippingShipmentSettingConfigurationModule : SettingConfigurationModule(ShippingShipmentSetting) {
    override fun configureValues() {
        setting(CREATE_STAGING_SHIPPING_TRACKERS_FOR_TEST_CODES) {
            staging {
                segments {
                    default {
                        directValue { true }
                    }
                }
            }
            production { singleValue { true } }
        }

        setting(HONOUR_COSTS_FINALIZED_TRANSITION_RESULT_261217) {
            staging { singleValue { false } }
            production { singleValue { false } }
        }

        setting(DTF_BILLING_ACCOUNTS_BY_DESTINATION) {
            productionAndStaging { singleValue { DtfBillingAccount.defaultForEveryDestination } }
        }

        setting(MAX_INTERNATIONAL_SHIPPING_DUTIES_COST_CENTS_220406) {
            staging { singleValue { moneyOf(800_00L, CurrencyUnit.USD) } }
            production { singleValue { moneyOf(800_00L, CurrencyUnit.USD) } }
        }

        setting(EASYPOST_SHIPPING_INSURANCE_CLAIM_FORM_LINK) {
            staging {
                singleValue {
                    "https://www.easypost.com/claim-form"
                }
            }
            production {
                singleValue {
                    "https://www.easypost.com/claim-form"
                }
            }
        }

        setting(EASYPOST_SHIPPING_INSURANCE_TOS_LINK) {
            staging {
                singleValue {
                    "https://www.easypost.com/legal/shipping-insurance"
                }
            }
            production {
                singleValue {
                    "https://www.easypost.com/legal/shipping-insurance"
                }
            }
        }

        setting(EASYPOST_END_SHIPPER_PER_BRAND_ENABLED) {
            staging { singleValue { true } }
            production { singleValue { true } }
        }

        setting(ENABLE_BRAND_PROVIDED_CARRIER_PROVIDER_RESOLUTION_261129) {
            staging { singleValue { false } }
            production { singleValue { false } }
        }

        setting(ENABLE_XB_DOCUMENT_UPLOAD) {
            productionAndStaging {
                segments {
                    audience("EUR Brands") {
                        criteria {
                            countryGroup = CountryGroup.EUROPE
                            userType = BRAND
                        }
                        directValue = true
                    }
                    default {
                        directValue { false }
                    }
                }
            }
        }

        setting(SWF_XB_DOCUMENT_UPLOAD_CARRIERS) {
            productionAndStaging {
                singleValue {
                    setOf(
                        ShipmentDocument.Carrier.UPS,
                        ShipmentDocument.Carrier.DHLEXPRESS,
                        ShipmentDocument.Carrier.UPS_DAP,
                    )
                }
            }
        }

        setting(SOYO_THIRD_PARTY_TRACKING_URL_CARRIERS) {
            productionAndStaging {
                singleValue {
                    listOf(
                        ShipmentTrackingCarrier.AUSTRALIA_POST,
                        ShipmentTrackingCarrier.ROYAL_MAIL,
                        ShipmentTrackingCarrier.DHL_ECOMMERCE,
                        ShipmentTrackingCarrier.DHL_EXPRESS,
                        ShipmentTrackingCarrier.COLISSIMO,
                        ShipmentTrackingCarrier.GSO,
                        ShipmentTrackingCarrier.GLS,
                        ShipmentTrackingCarrier.POSTNL,
                        ShipmentTrackingCarrier.PARCELFORCE,
                        ShipmentTrackingCarrier.EVRI,
                        ShipmentTrackingCarrier.YODEL,
                    )
                }
            }
        }

        setting(THIRD_PARTY_INTEGRATED_CARRIERS) {
            productionAndStaging {
                singleValue {
                    listOf(ShipmentTrackingCarrier.ROYAL_MAIL)
                }
            }
        }

        setting(FEDEX_EUROPE_ACCOUNT_NUMBERS_BY_COUNTRY) {
            productionAndStaging {
                singleValue {
                    mapOf(
                        "AUT" to "215544828",
                        "BEL" to "215544838",
                        "DEU" to "807054910",
                        "DNK" to "215521985",
                        "ESP" to "215552485",
                        "FIN" to "215521949",
                        "FRA" to "215544866",
                        "IRL" to "215527894",
                        "ITA" to "215540902",
                        "NLD" to "759354630",
                        "NOR" to "215521922",
                        "PRT" to "215522004",
                        "SWE" to "215527869",
                    )
                }
            }
        }

        setting(BAD_WEIGHT_BANNER_THRESHOLDS_BPS) {
            productionAndStaging {
                singleValue {
                    mapOf(
                        "lowerBoundBps" to 5_00L,
                        "upperBoundBps" to 5_00L,
                    )
                }
            }
        }

        setting(FRANCE_DHL_PICKUP_WINDOW_OVERRIDE) {
            productionAndStaging { singleValue { PickupWindowBounds(13, 18) } }
        }
    }
}
