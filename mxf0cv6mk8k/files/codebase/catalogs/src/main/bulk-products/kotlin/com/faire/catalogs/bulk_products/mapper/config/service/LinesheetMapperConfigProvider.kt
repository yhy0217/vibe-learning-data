package com.faire.catalogs.bulk_products.mapper.config.service

import com.faire.localization.LocaleKey
import com.faire.mapper.config.MapperConfig
import org.joda.money.CurrencyUnit
/**
 * LinesheetMapperConfigProvider is used to provide the configuration for the linesheet mapper.
 */
internal interface LinesheetMapperConfigProvider {
    fun get(locale: LocaleKey, currency: CurrencyUnit): MapperConfig
}
