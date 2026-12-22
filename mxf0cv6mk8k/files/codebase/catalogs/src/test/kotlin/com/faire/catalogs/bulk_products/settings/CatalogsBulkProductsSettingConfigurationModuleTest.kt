package com.faire.catalogs.bulk_products.settings

import com.faire.catalogs.bulk_products.settings.CatalogsBulkProductsSetting.BULK_IMAGE_MATCHER_BEHAVIOURS
import com.faire.catalogs.bulk_products.settings.CatalogsBulkProductsSetting.ENABLE_LLM_BULK_UPLOAD_AND_ACTIONS_261113
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.BulkImageMatcherBehaviour.Delivery
import com.faire.proto.data.BulkImageMatcherBehaviour.StatusBehaviour
import com.faire.proto.settings.FslSnapshot
import com.faire.settings.FakeSettings
import com.faire.settings.configuration.buildFsl
import com.faire.settings.dsl.FslContext
import com.google.gson.Gson
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource

private const val N41_BRANDS_SEGMENT = "n41-brands"

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class CatalogsBulkProductsSettingConfigurationModuleTest {
    private val gson = Gson()
    private val fakeSettings = FakeSettings.create(definitions = setOf(CatalogsBulkProductsSetting))
    private val llmBulkUploadAndActionsExperiment = LlmBulkUploadAndActionsExperiment(fakeSettings)

    @ParameterizedTest
    @EnumSource(value = FslSnapshot.Environment::class, names = ["STAGING", "PRODUCTION"])
    fun `should attach and keep the template status for every image matcher`(environment: FslSnapshot.Environment) {
        val configuration = listOf(CatalogsBulkProductsSettingConfigurationModule)
            .buildFsl(FslContext.newRootContext(gson))
            .getValue(BULK_IMAGE_MATCHER_BEHAVIOURS)
            .get(environment)
        fakeSettings.writeConfiguration(BULK_IMAGE_MATCHER_BEHAVIOURS, configuration)
        val resolver = BulkImageMatcherConfigResolver(
            settings = fakeSettings,
            llmBulkUploadAndActionsExperiment = llmBulkUploadAndActionsExperiment,
        )

        val configs = resolver.resolve(Token.generate<BRAND>())

        assertThat(configs.keys).containsExactlyInAnyOrderElementsOf(BulkImageMatcher.entries)
        assertThat(configs.values).containsOnly(
            BulkImageMatcherConfig(delivery = Delivery.ATTACH, statusBehaviour = StatusBehaviour.KEEP_TEMPLATE),
        )
    }

    @Test
    fun `should enable the LLM bulk upload experiment in production for a brand in the N41 brands segment`() {
        writeProductionLlmBulkUploadAndActionsConfiguration()
        val brandToken = Token.generate<BRAND>()
        fakeSettings.override(
            identifier = brandToken,
            setting = ENABLE_LLM_BULK_UPLOAD_AND_ACTIONS_261113,
            overrideBucketName = N41_BRANDS_SEGMENT,
        )

        assertThat(llmBulkUploadAndActionsExperiment.isEnabled(brandToken)).isTrue()
    }

    @Test
    fun `should keep the LLM bulk upload experiment disabled in production for a brand without an override`() {
        writeProductionLlmBulkUploadAndActionsConfiguration()

        assertThat(llmBulkUploadAndActionsExperiment.isEnabled(Token.generate<BRAND>())).isFalse()
    }

    private fun writeProductionLlmBulkUploadAndActionsConfiguration() {
        val configuration = listOf(CatalogsBulkProductsSettingConfigurationModule)
            .buildFsl(FslContext.newRootContext(gson))
            .getValue(ENABLE_LLM_BULK_UPLOAD_AND_ACTIONS_261113)
            .get(FslSnapshot.Environment.PRODUCTION)
        fakeSettings.writeConfiguration(ENABLE_LLM_BULK_UPLOAD_AND_ACTIONS_261113, configuration)
    }
}
