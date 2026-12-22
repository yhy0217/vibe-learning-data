package com.faire.shipping

import com.faire.core.localization.RealDateFormatter
import com.faire.core.localization.StringTranslatorModule
import com.faire.core.misk.inject.KAbstractModule
import com.faire.localization.DateFormatter

object ShippingLocalizationModule : KAbstractModule() {
    override fun configure() {
        install(StringTranslatorModule)
        bind<DateFormatter>().to<RealDateFormatter>()
        bind<DateFormatter.Factory>().to<RealDateFormatter.Factory>()
    }
}
