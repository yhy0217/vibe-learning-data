package com.faire.catalogs.bulk_products.mapper

import com.faire.catalogs.bulk_products.service.BulkUploaderLocalizedStrings
import com.faire.core.localization.SeededLocaleKeyModule
import com.faire.core.localization.TestStringTranslatorModule
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.vendor.amazon.s3.TestAmazonS3Module
import com.faire.documents.FakeInternalDocumentClientModule
import com.faire.money.MoneyChanger
import com.faire.money.NoopMoneyChanger
import com.faire.persistence.FakeMysqlModule
import com.faire.settings.TestSettingsMementoModule
import com.faire.vendor.portkey.FakePortkeyModule
import io.mockk.every
import io.mockk.mockk

private const val PRODUCTS_SHEET_NAME = "Products"

object LinesheetMapperTestModule : KAbstractModule() {
    override fun configure() {
        install(FakeMysqlModule)
        install(TestSettingsMementoModule)
        install(SeededLocaleKeyModule)
        install(TestStringTranslatorModule)
        install(TestAmazonS3Module)
        install(FakeInternalDocumentClientModule)
        install(LinesheetMapperModule)
        install(FakePortkeyModule)
        bind<BulkUploaderLocalizedStrings>().toInstance(
            mockk {
                every { getProducts(any()) } returns PRODUCTS_SHEET_NAME
            },
        )
        bind<MoneyChanger>().toInstance(NoopMoneyChanger)
    }
}
