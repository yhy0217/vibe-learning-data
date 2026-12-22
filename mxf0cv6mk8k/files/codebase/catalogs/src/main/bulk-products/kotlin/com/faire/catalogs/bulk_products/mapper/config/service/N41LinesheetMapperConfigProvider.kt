package com.faire.catalogs.bulk_products.mapper.config.service

import com.faire.catalogs.bulk_products.ProductColumnIdentifier
import com.faire.catalogs.bulk_products.n41.n41LinesheetMapperConfig
import com.faire.catalogs.bulk_products.service.BulkUploaderLocalizedStrings
import com.faire.catalogs.bulk_products.service.LocaleKeyToColumnIdentifierMapper
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.LocaleKey
import com.faire.localization.StringTranslator
import com.faire.mapper.config.MapperConfig
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.money.CurrencyUnit

@Singleton
@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class N41LinesheetMapperConfigProvider @Inject constructor(
    private val stringTranslator: StringTranslator,
    private val bulkUploaderLocalizedStrings: BulkUploaderLocalizedStrings,
) : LinesheetMapperConfigProvider {
    override fun get(locale: LocaleKey, currency: CurrencyUnit): MapperConfig {
        val productNameColumn = LocaleKeyToColumnIdentifierMapper.mapFromLocaleKeyToProductNameColumnIdentifier(locale)
            ?.value
            ?: ProductColumnIdentifier.PRODUCT_NAME_ENGLISH.value
        return n41LinesheetMapperConfig(
            stringTranslator = stringTranslator,
            locale = locale,
            currency = currency,
            productNameColumn = productNameColumn,
            sheetName = bulkUploaderLocalizedStrings.getProducts(locale),
        )
    }
}
