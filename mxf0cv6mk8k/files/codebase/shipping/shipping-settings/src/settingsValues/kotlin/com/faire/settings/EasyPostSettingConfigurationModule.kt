package com.faire.settings

import com.faire.address.Country.AUS
import com.faire.address.Country.AUT
import com.faire.address.Country.BEL
import com.faire.address.Country.CAN
import com.faire.address.Country.DEU
import com.faire.address.Country.DNK
import com.faire.address.Country.ESP
import com.faire.address.Country.FIN
import com.faire.address.Country.FRA
import com.faire.address.Country.GBR
import com.faire.address.Country.IRL
import com.faire.address.Country.ITA
import com.faire.address.Country.NLD
import com.faire.address.Country.PRT
import com.faire.address.Country.SWE
import com.faire.proto.easypost.EasyPostCarrierAccount
import com.faire.settings.EasyPostSetting.CARRIER_WITH_SELECTED_RATE_DUPLICATION
import com.faire.settings.EasyPostSetting.EASYPOST_CARRIER_ACCOUNTS_V2
import com.faire.settings.EasyPostSetting.EASY_POST_RATE_INFLATION
import com.faire.settings.EasyPostSetting.ENABLE_FUZZY_BRAND_PROVIDED_SHIPPING_PROVIDER_MATCH_260731
import com.faire.settings.configuration.SettingConfigurationModule
import com.faire.shipments.ShipmentCarrier
import com.faire.shipments.data.CarrierAccounts.DEFAULT_FEDEX_CARRIER_ACCOUNT
import com.faire.shipments.data.CarrierAccounts.DEFAULT_UPS_CARRIER_ACCOUNT
import com.faire.shipments.data.CarrierAccounts.DEFAULT_USPS_CARRIER_ACCOUNT
import org.jetbrains.annotations.VisibleForTesting

internal class EasyPostSettingConfigurationModule : SettingConfigurationModule(EasyPostSetting) {
    override fun configureValues() {
        setting(CARRIER_WITH_SELECTED_RATE_DUPLICATION) {
            productionAndStaging {
                singleValue {
                    listOf(
                        ShipmentCarrier.UPS.easyPostName,
                        ShipmentCarrier.UPS_DAP.easyPostName,
                        ShipmentCarrier.DHL_EXPRESS.easyPostName,
                    )
                }
            }
        }

        setting(EASYPOST_CARRIER_ACCOUNTS_V2) {
            productionAndStaging {
                segments {
                    audience("BEL_CARRIERS") {
                        criteria { countries = mutableListOf(BEL) }
                        directValue { EASYPOST_CARRIER_ACCOUNTS_MAP[BEL].orEmpty() }
                    }
                    audience("DNK_CARRIERS") {
                        criteria { countries = mutableListOf(DNK) }
                        directValue { EASYPOST_CARRIER_ACCOUNTS_MAP[DNK].orEmpty() }
                    }
                    audience("DEU_CARRIERS") {
                        criteria { countries = mutableListOf(DEU) }
                        directValue { EASYPOST_CARRIER_ACCOUNTS_MAP[DEU].orEmpty() }
                    }
                    audience("ESP_CARRIERS") {
                        criteria { countries = mutableListOf(ESP) }
                        directValue { EASYPOST_CARRIER_ACCOUNTS_MAP[ESP].orEmpty() }
                    }
                    audience("FIN_CARRIERS") {
                        criteria { countries = mutableListOf(FIN) }
                        directValue { EASYPOST_CARRIER_ACCOUNTS_MAP[FIN].orEmpty() }
                    }
                    audience("FRA_CARRIERS") {
                        criteria { countries = mutableListOf(FRA) }
                        directValue { EASYPOST_CARRIER_ACCOUNTS_MAP[FRA].orEmpty() }
                    }
                    audience("GBR_CARRIERS") {
                        criteria { countries = mutableListOf(GBR) }
                        directValue { EASYPOST_CARRIER_ACCOUNTS_MAP[GBR].orEmpty() }
                    }
                    audience("ITA_CARRIERS") {
                        criteria { countries = mutableListOf(ITA) }
                        directValue { EASYPOST_CARRIER_ACCOUNTS_MAP[ITA].orEmpty() }
                    }
                    audience("NLD_CARRIERS") {
                        criteria { countries = mutableListOf(NLD) }
                        directValue { EASYPOST_CARRIER_ACCOUNTS_MAP[NLD].orEmpty() }
                    }
                    audience("PRT_CARRIERS") {
                        criteria { countries = mutableListOf(PRT) }
                        directValue { EASYPOST_CARRIER_ACCOUNTS_MAP[PRT].orEmpty() }
                    }
                    audience("SWE_CARRIERS") {
                        criteria { countries = mutableListOf(SWE) }
                        directValue { EASYPOST_CARRIER_ACCOUNTS_MAP[SWE].orEmpty() }
                    }
                    audience("IRL_CARRIERS") {
                        criteria { countries = mutableListOf(IRL) }
                        directValue { EASYPOST_CARRIER_ACCOUNTS_MAP[IRL].orEmpty() }
                    }
                    audience("AUT_CARRIERS") {
                        criteria { countries = mutableListOf(AUT) }
                        directValue { EASYPOST_CARRIER_ACCOUNTS_MAP[AUT].orEmpty() }
                    }
                    audience("CAN_CARRIERS") {
                        criteria { countries = mutableListOf(CAN) }
                        directValue { EASYPOST_CARRIER_ACCOUNTS_MAP[CAN].orEmpty() }
                    }
                    audience("AUS_CARRIERS") {
                        criteria { countries = mutableListOf(AUS) }
                        directValue { EASYPOST_CARRIER_ACCOUNTS_MAP[AUS].orEmpty() }
                    }
                    audience("default_carriers") {
                        directValue { EASYPOST_CARRIER_ACCOUNTS_DEFAULT }
                    }
                }
            }
        }

        setting(EASY_POST_RATE_INFLATION) {
            productionAndStaging {
                singleValue {
                    mapOf()
                }
            }
        }

        setting(ENABLE_FUZZY_BRAND_PROVIDED_SHIPPING_PROVIDER_MATCH_260731) {
            staging { singleValue { true } }
            production { singleValue { false } }
        }
    }

    companion object {
        // Should verify if [EasyPostSettingConfigurationModuleTest] needs to be updated
        // when modifying the carrier accounts below (i.e. adding a new country)
        @VisibleForTesting
        internal val EASYPOST_CARRIER_ACCOUNTS_MAP = mapOf(
            BEL to listOf(
                EasyPostCarrierAccount(id = "ca_dc89473320014ee1988e5e0f0f728923"),
            ),
            DEU to listOf(
                EasyPostCarrierAccount(id = "ca_469f74b7f6fd4f72ac14d8255ec87f73"),
            ),
            DNK to listOf(
                EasyPostCarrierAccount(id = "ca_f7a14faf03f84a198cac79a811654fc1"),
            ),
            ESP to listOf(
                EasyPostCarrierAccount(id = "ca_4202b73e38054954a6781e4fa7f8888b"),
            ),
            FIN to listOf(
                EasyPostCarrierAccount(id = "ca_a30a8508c6fa416e8fac91b3e8b028fe"),
            ),
            FRA to listOf(
                EasyPostCarrierAccount(id = "ca_5dc1bc8ca9924c14941e048d65d953ed"),
            ),
            GBR to listOf(
                EasyPostCarrierAccount(id = "ca_9a00b66917f94113818ee095664d8775"),
                EasyPostCarrierAccount(id = "ca_fd557e1bcafb4dcaafc7bc6e6f3ad33c"),
            ),
            ITA to listOf(
                EasyPostCarrierAccount(id = "ca_7f03e59ef5064de4aee7c1a421ad38d1"),
            ),
            NLD to listOf(
                EasyPostCarrierAccount(id = "ca_f744d8c1a8b342339eb12e6a176437e1"),
            ),
            PRT to listOf(
                EasyPostCarrierAccount(id = "ca_26cbb49a696c4f619f1227100b34133d"),
            ),
            SWE to listOf(
                EasyPostCarrierAccount(id = "ca_cba01c8153e54bd3ac8f40e83e2dd24c"),
            ),
            IRL to listOf(
                EasyPostCarrierAccount(id = "ca_cddd6e60bd4b4ac99808642a3c356814"),
            ),
            AUT to listOf(
                EasyPostCarrierAccount(id = "ca_e67875b854c94c6f93cfc83a3e5df17f"),
            ),
            CAN to listOf(
                EasyPostCarrierAccount(id = "ca_ce8f6a200d2a47a295c0a0fb1c81c25b"),
                EasyPostCarrierAccount(id = "ca_b2567ed139b247f8ac1d31915af59369"),
            ),
            AUS to listOf(
                EasyPostCarrierAccount(id = "ca_2598d8cd339e400d9cdf3e052c037455"),
            ),
        )

        @VisibleForTesting
        internal val EASYPOST_CARRIER_ACCOUNTS_DEFAULT = listOf(
            DEFAULT_FEDEX_CARRIER_ACCOUNT,
            DEFAULT_UPS_CARRIER_ACCOUNT,
            DEFAULT_USPS_CARRIER_ACCOUNT,
        )
    }
}
