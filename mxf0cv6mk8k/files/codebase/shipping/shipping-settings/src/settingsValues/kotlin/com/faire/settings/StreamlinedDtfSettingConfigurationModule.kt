package com.faire.settings

import com.faire.proto.shipping.DtfInvoiceFeedModeEnum.DtfInvoiceFeedMode
import com.faire.settings.StreamlinedDtfSetting.DTF_CARRIER_INVOICE_FEED_MODES
import com.faire.settings.StreamlinedDtfSetting.DTF_CARRIER_INVOICE_RETRY_WINDOW_HOURS
import com.faire.settings.StreamlinedDtfSetting.DTF_FEDEX_BILLING_CURRENCIES
import com.faire.settings.configuration.SettingConfigurationModule

private val FEDEX_BILLING_CURRENCIES = mapOf(DtfBillingAccount.FEDEX_US.accountNumber to "USD")

internal object StreamlinedDtfSettingConfigurationModule :
    SettingConfigurationModule(StreamlinedDtfSetting) {
    override fun configureValues() {
        setting(DTF_CARRIER_INVOICE_FEED_MODES) {
            staging { singleValue { DTF_CARRIER_INVOICE_FEED_MODES.metadata.defaultValue } }
            prerelease { singleValue { DTF_CARRIER_INVOICE_FEED_MODES.metadata.defaultValue } }
            production {
                singleValue {
                    mapOf(
                        "DHL_DUTY_INVOICES" to DtfInvoiceFeedMode.ENABLED,
                        "DHL_SFTP" to DtfInvoiceFeedMode.SKIPPED,
                        "FEDEX_US_CA" to DtfInvoiceFeedMode.ENABLED,
                        "UPS_EDI" to DtfInvoiceFeedMode.ENABLED,
                    )
                }
            }
        }

        setting(DTF_FEDEX_BILLING_CURRENCIES) {
            staging { singleValue { FEDEX_BILLING_CURRENCIES } }
            prerelease { singleValue { FEDEX_BILLING_CURRENCIES } }
            production { singleValue { FEDEX_BILLING_CURRENCIES } }
        }

        setting(DTF_CARRIER_INVOICE_RETRY_WINDOW_HOURS) {
            staging { singleValue { 168 } }
            prerelease { singleValue { 168 } }
            production { singleValue { 720 } }
        }
    }
}
