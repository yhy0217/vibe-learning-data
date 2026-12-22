package com.faire.shop_integration.fsl_settings

import com.faire.api.isBadRequest
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.settings.FakeSettingAssignmentRecorder
import com.faire.settings.SettingsMutator
import com.faire.settings.TestSetting
import com.faire.settings.configuration.SettingConfigurationModule
import com.faire.settings.definitions.ExperimentSetting
import com.faire.settings.definitions.SettingIdentifierType
import com.faire.settings.definitions.SettingsFrameworkMetadata
import com.faire.settings.definitions.SettingsFrameworkMetadata.SerializeToClient
import com.faire.settings.definitions.collections.ObjectSettingsCollectionDefinition
import com.faire.shop_integration.BatchAssignShopifyFslSettingRequest
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Provider
import com.google.inject.util.Modules
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_HOME)
internal class BatchAssignShopifyFslSettingActionTest {
    @MiskTestModule
    val module = Modules.combine(
        TestBrandsShopifyModule(),
        TestSettingConfigurationModule,
    )!!

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var settingAssignmentRecorder: FakeSettingAssignmentRecorder

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var clock: TestClock

    private lateinit var brandsPosTester: BrandsPosTester

    @BeforeEach
    fun setup() {
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()
        settingAssignmentRecorder.reset()
    }

    @Test
    fun `successfully assigns settings for linked brand`() {
        settingsMutator.writeConfiguration(TestSettingCollection.SHOPIFY_TEST_EXPERIMENT) {
            abTest(controlValue = false, treatmentValue = true) {
                traffic = percent(100)
            }
        }

        val request = BatchAssignShopifyFslSettingRequest(
            assignments = listOf(
                BatchAssignShopifyFslSettingRequest.Assignment(
                    setting = TestSettingCollection.SHOPIFY_TEST_EXPERIMENT.name,
                    createdAt = null,
                ),
            ),
        )

        val response = brandsPosTester.batchAssignFslSettings(request)

        assertThat(response).isNotNull()
        assertThat(settingAssignmentRecorder.countAssignments(TestSettingCollection.SHOPIFY_TEST_EXPERIMENT)).isEqualTo(1)
    }

    @Test
    fun `skips settings not exposed to Shopify channel`() {
        settingsMutator.writeConfiguration(TestSettingCollection.NON_SHOPIFY_EXPERIMENT) {
            abTest(controlValue = false, treatmentValue = true) {
                traffic = percent(100)
            }
        }

        val request = BatchAssignShopifyFslSettingRequest(
            assignments = listOf(
                BatchAssignShopifyFslSettingRequest.Assignment(
                    setting = TestSettingCollection.NON_SHOPIFY_EXPERIMENT.name,
                    createdAt = null,
                ),
            ),
        )

        val response = brandsPosTester.batchAssignFslSettings(request)

        assertThat(response).isNotNull()
        assertThat(settingAssignmentRecorder.countAssignments(TestSettingCollection.NON_SHOPIFY_EXPERIMENT)).isEqualTo(0)
    }

    @Test
    fun `throws on empty assignments list`() {
        val request = BatchAssignShopifyFslSettingRequest(
            assignments = listOf(),
        )

        assertThatThrownBy {
            brandsPosTester.batchAssignFslSettings(request)
        }.isBadRequest()
    }

    @Test
    fun `assigns multiple settings in batch`() {
        settingsMutator.writeConfiguration(TestSettingCollection.SHOPIFY_TEST_EXPERIMENT) {
            abTest(controlValue = false, treatmentValue = true) {
                traffic = percent(100)
            }
        }

        settingsMutator.writeConfiguration(TestSettingCollection.SHOPIFY_TEST_EXPERIMENT_2) {
            abTest(controlValue = "control", treatmentValue = "treatment") {
                traffic = percent(100)
            }
        }

        val request = BatchAssignShopifyFslSettingRequest(
            assignments = listOf(
                BatchAssignShopifyFslSettingRequest.Assignment(
                    setting = TestSettingCollection.SHOPIFY_TEST_EXPERIMENT.name,
                    createdAt = null,
                ),
                BatchAssignShopifyFslSettingRequest.Assignment(
                    setting = TestSettingCollection.SHOPIFY_TEST_EXPERIMENT_2.name,
                    createdAt = null,
                ),
            ),
        )

        val response = brandsPosTester.batchAssignFslSettings(request)

        assertThat(response).isNotNull()
        assertThat(settingAssignmentRecorder.countAssignments(TestSettingCollection.SHOPIFY_TEST_EXPERIMENT)).isEqualTo(1)
        assertThat(settingAssignmentRecorder.countAssignments(TestSettingCollection.SHOPIFY_TEST_EXPERIMENT_2)).isEqualTo(1)
    }

    @Test
    fun `accepts createdAt timestamp in assignment`() {
        settingsMutator.writeConfiguration(TestSettingCollection.SHOPIFY_TEST_EXPERIMENT) {
            abTest(controlValue = false, treatmentValue = true) {
                traffic = percent(100)
            }
        }

        val createdAtMillis = clock.currentTimeMillis()

        val request = BatchAssignShopifyFslSettingRequest(
            assignments = listOf(
                BatchAssignShopifyFslSettingRequest.Assignment(
                    setting = TestSettingCollection.SHOPIFY_TEST_EXPERIMENT.name,
                    createdAt = createdAtMillis,
                ),
            ),
        )

        val response = brandsPosTester.batchAssignFslSettings(request)

        assertThat(response).isNotNull()
        assertThat(settingAssignmentRecorder.countAssignments(TestSettingCollection.SHOPIFY_TEST_EXPERIMENT)).isEqualTo(1)
    }

    @TestSetting
    private object TestSettingCollection : ObjectSettingsCollectionDefinition(ProductArea.BRAND_SHOPIFY_HOME) {
        val SHOPIFY_TEST_EXPERIMENT: ExperimentSetting<Boolean, Token<BRAND>> by experiment(
            identifierType = SettingIdentifierType.BrandToken,
            defaultValue = false,
            defaultTestValue = false,
            docs = "Test experiment for Shopify batch assignment",
            notifyAfter = "2050-01-01",
            exposeToPages = exposeToPages(
                SettingsFrameworkMetadata.SettingValueVisibility.PUBLIC,
                SerializeToClient.SHOPIFY_SALES_CHANNEL,
            ),
        )

        val SHOPIFY_TEST_EXPERIMENT_2: ExperimentSetting<String, Token<BRAND>> by experiment(
            identifierType = SettingIdentifierType.BrandToken,
            defaultValue = "control",
            defaultTestValue = "control",
            docs = "Second test experiment for Shopify batch assignment",
            notifyAfter = "2050-01-01",
            exposeToPages = exposeToPages(
                SettingsFrameworkMetadata.SettingValueVisibility.PUBLIC,
                SerializeToClient.SHOPIFY_SALES_CHANNEL,
            ),
        )

        val NON_SHOPIFY_EXPERIMENT: ExperimentSetting<Boolean, Token<BRAND>> by experiment(
            identifierType = SettingIdentifierType.BrandToken,
            defaultValue = false,
            defaultTestValue = false,
            docs = "Test experiment NOT exposed to Shopify",
            notifyAfter = "2050-01-01",
            exposeToPages = exposeToPages(
                SettingsFrameworkMetadata.SettingValueVisibility.PUBLIC,
            ),
        )
    }

    @TestSetting
    private object TestSettingConfigurationModule : SettingConfigurationModule(TestSettingCollection) {
        override fun configureValues() {
        }
    }
}
