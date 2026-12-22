package com.faire.shop_integration.fsl_settings

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionData
import com.faire.proto.settings.FslSnapshot
import com.faire.proto.settings.SettingConfiguration
import com.faire.settings.MultiServiceSettingRegistry
import com.faire.settings.definitions.BaseFrameworkMetadata
import com.faire.settings.definitions.SettingsFrameworkMetadata.SerializeToClient
import com.faire.shop_integration.faire.brand.BrandLinkScoping
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.gson.JsonElement
import com.google.gson.JsonPrimitive
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_HOME)
internal class GetShopifyFslSettingsActionTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var brandLinkScoping: BrandLinkScoping

    private lateinit var brandsPosTester: BrandsPosTester
    private lateinit var testRegistry: TestMultiServiceSettingRegistry

    @BeforeEach
    fun setup() {
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()
        testRegistry = TestMultiServiceSettingRegistry()
    }

    @Test
    fun `returns empty settings map when no settings are registered`() {
        testRegistry.setMockSettings(mapOf())
        val action = GetShopifyFslSettingsAction(brandLinkScoping, testRegistry)

        val brandToken = checkNotNull(brandsPosTester.brandToken)
        val response = brandLinkScoping.inFaireBrandScope(brandToken, useReplica = false) {
            action.getFslSettings()
        }

        assertThat(response.settings).isEmpty()
    }

    @Test
    fun `returns multiple settings with correct keys and JSON-serialized values`() {
        val mockSettings = mapOf<String, JsonElement>(
            "ENABLE_FEATURE_A" to JsonPrimitive(true),
            "ENABLE_FEATURE_B" to JsonPrimitive(false),
            "MAX_RETRY_COUNT" to JsonPrimitive(5),
            "API_ENDPOINT" to JsonPrimitive("https://api.example.com"),
            "TIMEOUT_MS" to JsonPrimitive(3000),
        )

        testRegistry.setMockSettings(mockSettings)
        val action = GetShopifyFslSettingsAction(brandLinkScoping, testRegistry)

        val brandToken = checkNotNull(brandsPosTester.brandToken)
        val response = brandLinkScoping.inFaireBrandScope(brandToken, useReplica = false) {
            action.getFslSettings()
        }

        assertThat(response.settings.keys).containsExactlyInAnyOrderElementsOf(mockSettings.keys)
        assertThat(response.settings).hasSize(5)

        assertThat(response.settings["ENABLE_FEATURE_A"]).isEqualTo("true")
        assertThat(response.settings["ENABLE_FEATURE_B"]).isEqualTo("false")
        assertThat(response.settings["MAX_RETRY_COUNT"]).isEqualTo("5")
        assertThat(response.settings["API_ENDPOINT"]).isEqualTo("\"https://api.example.com\"")
        assertThat(response.settings["TIMEOUT_MS"]).isEqualTo("3000")

        for (value in response.settings.values) {
            assertThat(value).isInstanceOf(String::class.java)
        }
    }

    private class TestMultiServiceSettingRegistry : MultiServiceSettingRegistry {
        private var mockSettings: Map<String, JsonElement> = mapOf()

        fun setMockSettings(settings: Map<String, JsonElement>) {
            mockSettings = settings
        }

        override fun getBrandSettingsValuesToSerialize(
            brandToken: Token<BRAND>,
            vararg clientTypes: SerializeToClient,
        ): Map<String, JsonElement> {
            return mockSettings
        }

        override fun getCodeConfigurations(settingNames: Collection<String>): Map<String, SettingConfiguration> {
            throw UnsupportedOperationException()
        }

        override fun getConfiguration(settingNames: Collection<String>): Map<String, SettingConfiguration> {
            throw UnsupportedOperationException()
        }

        override fun getPastConfigurations(settingName: String, limit: Int): List<MultiServiceSettingRegistry.PastConfiguration> {
            throw UnsupportedOperationException()
        }

        override fun listSettings(): Set<String> {
            throw UnsupportedOperationException()
        }

        override fun getDefinitions(settingNames: Collection<String>): Set<FslSnapshot.Definition> {
            throw UnsupportedOperationException()
        }

        override fun getSerializedMetadata(client: SerializeToClient): Set<BaseFrameworkMetadata> {
            throw UnsupportedOperationException()
        }

        override fun getMonitoredPerformanceMetadata(client: SerializeToClient): Set<BaseFrameworkMetadata> {
            throw UnsupportedOperationException()
        }

        override fun getSettingsValuesToSerialize(
            sessionData: SessionData?,
            vararg clientTypes: SerializeToClient,
            widgetSessionIdentifier: String?,
        ): Map<String, JsonElement> {
            throw UnsupportedOperationException()
        }
    }
}
