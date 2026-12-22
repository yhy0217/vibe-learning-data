package com.faire.catalogs.bulk_products.column_definition_builders.post_activation

import com.faire.api.isInstanceOf
import com.faire.catalogs.bulk_products.service.BulkUploaderLocalizedStrings
import com.faire.catalogs.bulk_products.service.ManuallySetBrandTokenForBulkUpload
import com.faire.catalogs.bulk_products.service.ProductOrOptionData
import com.faire.catalogs.bulk_products.settings.CatalogsBulkProductsSetting
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.localization.FakeEnglishStringTranslator
import com.faire.core.misk.inject.KAbstractModule
import com.faire.localization.StringTranslator
import com.faire.product.CustomizationFieldsSettings
import com.faire.settings.FakeSettings
import com.faire.settings.Settings
import com.faire.xlsx.columns.ColumnDefinition
import com.faire.xlsx.result.XlsxResult
import com.google.inject.Guice
import com.google.inject.Injector
import com.google.inject.TypeLiteral
import io.mockk.mockk
import misk.scope.ActionScoped
import org.assertj.core.api.Assertions.assertThat
import java.util.Optional

private val sessionBrandTokenType =
    object : TypeLiteral<ActionScoped<@JvmSuppressWildcards Optional<Token<BRAND>>>>() {}
private val manuallySetBrandTokenType =
    object : TypeLiteral<ActionScoped<@JvmSuppressWildcards Optional<ManuallySetBrandTokenForBulkUpload>>>() {}

object CustomizationColumnBuilderTestSupport {
    const val COLUMN_INDEX = 7

    fun customizationSettings(): FakeSettings =
        FakeSettings.create(definitions = setOf(CustomizationFieldsSettings, CatalogsBulkProductsSetting))

    fun builderInjector(settings: Settings, manuallySetBrandToken: Token<BRAND>): Injector = Guice.createInjector(
        object : KAbstractModule() {
            override fun configure() {
                bind<StringTranslator>().toInstance(FakeEnglishStringTranslator())
                bind<BulkUploaderLocalizedStrings>().toInstance(mockk(relaxed = true))
                bind<Settings>().toInstance(settings)
                bind(sessionBrandTokenType).toInstance(ActionScoped.of(Optional.empty<Token<BRAND>>()))
                bind(manuallySetBrandTokenType).toInstance(
                    ActionScoped.of(Optional.of(ManuallySetBrandTokenForBulkUpload(manuallySetBrandToken))),
                )
            }
        },
    )
}

internal fun ProductOrOptionData.decoratedBy(
    column: ColumnDefinition<ProductOrOptionData>,
    cellValue: String,
): ProductOrOptionData {
    val result = column.readAndValidate(cellValue)
    assertThat(result).isInstanceOf<XlsxResult.Success<*>>()
    return (result as XlsxResult.Success).value.decorate(this)
}
