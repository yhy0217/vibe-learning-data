package com.faire.catalogs.bulk_products.settings

import com.faire.catalogs.bulk_products.settings.CatalogsBulkProductsSetting.ENABLE_LLM_BULK_UPLOAD_AND_ACTIONS_261113
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class LlmBulkUploadAndActionsExperimentTest {
    private val brandToken = Token.generate<BRAND>()
    private val settings: Settings = mockk()
    private val experiment = LlmBulkUploadAndActionsExperiment(settings)

    @Test
    fun `isEnabled returns true when the setting is on for the brand`() {
        every { settings.get(brandToken, ENABLE_LLM_BULK_UPLOAD_AND_ACTIONS_261113) } returns true

        assertThat(experiment.isEnabled(brandToken)).isTrue()
    }

    @Test
    fun `isEnabled returns false when the setting is off for the brand`() {
        every { settings.get(brandToken, ENABLE_LLM_BULK_UPLOAD_AND_ACTIONS_261113) } returns false

        assertThat(experiment.isEnabled(brandToken)).isFalse()
    }
}
