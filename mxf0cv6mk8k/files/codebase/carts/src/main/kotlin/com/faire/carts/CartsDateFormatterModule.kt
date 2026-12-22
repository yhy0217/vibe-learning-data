package com.faire.carts

import com.faire.core.localization.RealDateFormatter
import com.faire.core.misk.inject.KAbstractModule
import com.faire.localization.DateFormatter

internal object CartsDateFormatterModule : KAbstractModule() {
    override fun configure() {
        bind<DateFormatter>().to<RealDateFormatter>()
        bind<DateFormatter.Factory>().to<RealDateFormatter.Factory>()
    }
}
