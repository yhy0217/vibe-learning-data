package com.faire.catalogs.brand.invoices

import com.faire.catalogs.brand.invoices.BrandInvoiceProductSettings.ENABLE_DELETE_PRODUCT_ON_OPEN_INVOICE_260817
import com.faire.settings.configuration.SettingConfigurationModule

internal object BrandInvoiceProductSettingsModule : SettingConfigurationModule(BrandInvoiceProductSettings) {
    override fun configureValues() {
        setting(ENABLE_DELETE_PRODUCT_ON_OPEN_INVOICE_260817) {
            staging {
                segments {
                    testSegment("testing") { directValue { true } }
                    default { directValue { false } }
                }
            }
            production { singleValue { false } }
        }
    }
}
