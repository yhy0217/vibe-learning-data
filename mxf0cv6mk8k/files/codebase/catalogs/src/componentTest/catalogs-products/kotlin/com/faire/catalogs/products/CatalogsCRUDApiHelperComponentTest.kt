package com.faire.catalogs.products

import com.faire.brands.BrandEvent
import com.faire.catalogs.CatalogsBuildersComponentTestModule
import com.faire.catalogs.CatalogsCRUDApiHelper
import com.faire.catalogs.product_change_history.FakeProductChangeSourceContextModule
import com.faire.catalogs.settings.CatalogsTranslatedStringsSettings.DISABLE_LOCALIZATION_KEY_INDEX_IN_CATALOGS_261016
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.updateProduct
import com.faire.core.localization.persistence.TestLocalizationLookaheadDynamoModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.TestSessionDataProvider
import com.faire.settings.LocalizationDataSetting.ENABLE_LOOKAHEAD_LOCALIZATION
import com.faire.settings.SettingsMutator
import com.google.inject.Provider
import com.google.inject.util.Modules
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = false)
@TagProductArea(ProductArea.TRANSLATIONS)
internal class CatalogsCRUDApiHelperComponentTest {
    @MiskTestModule
    private val module = Modules.override(CatalogsBuildersComponentTestModule, TestCatalogsProductsModule)
        .with(TestLocalizationLookaheadDynamoModule, FakeProductChangeSourceContextModule)

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var catalogsCRUDApiHelper: CatalogsCRUDApiHelper

    @Inject
    private lateinit var staleDynamoProductFixture: StaleDynamoProductFixture

    @Inject
    private lateinit var sessionDataProvider: TestSessionDataProvider

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    private lateinit var brand: BrandEvent

    @BeforeEach
    fun setUp() {
        brand = brandBuilderProvider.get().build()
        sessionDataProvider.setBrandUser(brandToken = brand.token)
        settingsMutator.writeSingleValue(DISABLE_LOCALIZATION_KEY_INDEX_IN_CATALOGS_261016, false)
        settingsMutator.writeSingleValue(ENABLE_LOOKAHEAD_LOCALIZATION, true)
    }

    @Test
    fun `update returns the edited product over a stale dynamo row`() {
        val productUpdate = staleDynamoProductFixture.editedUpdate(staleDynamoProductFixture.create(brand))

        val updatedProduct = catalogsCRUDApiHelper.updateProduct(product = productUpdate)

        staleDynamoProductFixture.assertEditedText(updatedProduct)
    }
}
