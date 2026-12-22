package com.faire.catalogs.bulk_products.settings

import com.faire.catalogs.bulk_products.settings.CatalogsBulkProductsSetting.BULK_IMAGE_MATCHER_BEHAVIOURS
import com.faire.catalogs.bulk_products.settings.CatalogsBulkProductsSetting.ENABLE_LLM_BULK_UPLOAD_AND_ACTIONS_261113
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestWarningAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.BulkImageMatcherBehaviour
import com.faire.proto.data.BulkImageMatcherBehaviour.Delivery
import com.faire.proto.data.BulkImageMatcherBehaviour.StatusBehaviour
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private val DEFAULT_CONFIG = BulkImageMatcherConfig(
    delivery = Delivery.LOG_ONLY,
    statusBehaviour = StatusBehaviour.KEEP_TEMPLATE,
)

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class BulkImageMatcherConfigResolverTest {
    private val brandToken = Token.generate<BRAND>()
    private val settings: Settings = mockk()
    private val resolver = BulkImageMatcherConfigResolver(
        settings = settings,
        llmBulkUploadAndActionsExperiment = LlmBulkUploadAndActionsExperiment(settings),
    )

    @BeforeEach
    fun setUp() {
        Logger.addExternalLoggerFactory(TestWarningAppender.getFactory())
        TestWarningAppender.reset()
        every { settings.get(brandToken, ENABLE_LLM_BULK_UPLOAD_AND_ACTIONS_261113) } returns true
    }

    @Test
    fun `should return the configured behaviour of every matcher`() {
        givenBehaviours(
            mapOf(
                BulkImageMatcher.SKU.name to behaviour(Delivery.ATTACH, StatusBehaviour.KEEP_TEMPLATE),
                BulkImageMatcher.STYLE_CODE.name to behaviour(Delivery.ATTACH, StatusBehaviour.STAY_DRAFT),
                BulkImageMatcher.IDENTIFIER_SUFFIX.name to behaviour(Delivery.LOG_ONLY, StatusBehaviour.STAY_DRAFT),
                BulkImageMatcher.NORMALISED_PRODUCT_NAME.name to
                    behaviour(Delivery.LOG_ONLY, StatusBehaviour.KEEP_TEMPLATE),
            ),
        )

        assertThat(resolver.resolve(brandToken)).containsExactlyInAnyOrderEntriesOf(
            mapOf(
                BulkImageMatcher.SKU to BulkImageMatcherConfig(Delivery.ATTACH, StatusBehaviour.KEEP_TEMPLATE),
                BulkImageMatcher.STYLE_CODE to BulkImageMatcherConfig(Delivery.ATTACH, StatusBehaviour.STAY_DRAFT),
                BulkImageMatcher.IDENTIFIER_SUFFIX to
                    BulkImageMatcherConfig(Delivery.LOG_ONLY, StatusBehaviour.STAY_DRAFT),
                BulkImageMatcher.NORMALISED_PRODUCT_NAME to
                    BulkImageMatcherConfig(Delivery.LOG_ONLY, StatusBehaviour.KEEP_TEMPLATE),
            ),
        )
    }

    @Test
    fun `should give the defaults to a matcher whose key is missing`() {
        givenBehaviours(mapOf(BulkImageMatcher.SKU.name to behaviour(Delivery.ATTACH, StatusBehaviour.STAY_DRAFT)))

        val configs = resolver.resolve(brandToken)

        assertThat(configs.getValue(BulkImageMatcher.SKU))
            .isEqualTo(BulkImageMatcherConfig(Delivery.ATTACH, StatusBehaviour.STAY_DRAFT))
        assertThat(configs - BulkImageMatcher.SKU).hasSize(3).allSatisfy { _, config ->
            assertThat(config).isEqualTo(DEFAULT_CONFIG)
        }
    }

    @Test
    fun `should give the defaults for UNKNOWN fields`() {
        givenBehaviours(
            mapOf(
                BulkImageMatcher.SKU.name to
                    behaviour(Delivery.DELIVERY_UNKNOWN, StatusBehaviour.STATUS_BEHAVIOUR_UNKNOWN),
            ),
        )

        assertThat(resolver.resolve(brandToken).getValue(BulkImageMatcher.SKU)).isEqualTo(DEFAULT_CONFIG)
    }

    @Test
    fun `should give the defaults for absent fields`() {
        givenBehaviours(
            mapOf(
                BulkImageMatcher.SKU.name to BulkImageMatcherBehaviour(),
                BulkImageMatcher.STYLE_CODE.name to BulkImageMatcherBehaviour(delivery = Delivery.ATTACH),
                BulkImageMatcher.IDENTIFIER_SUFFIX.name to
                    BulkImageMatcherBehaviour(statusBehaviour = StatusBehaviour.STAY_DRAFT),
            ),
        )

        val configs = resolver.resolve(brandToken)

        assertThat(configs.getValue(BulkImageMatcher.SKU)).isEqualTo(DEFAULT_CONFIG)
        assertThat(configs.getValue(BulkImageMatcher.STYLE_CODE))
            .isEqualTo(BulkImageMatcherConfig(Delivery.ATTACH, StatusBehaviour.KEEP_TEMPLATE))
        assertThat(configs.getValue(BulkImageMatcher.IDENTIFIER_SUFFIX))
            .isEqualTo(BulkImageMatcherConfig(Delivery.LOG_ONLY, StatusBehaviour.STAY_DRAFT))
    }

    @Test
    fun `should ignore keys that name no matcher`() {
        givenBehaviours(
            mapOf(
                "NOT_A_MATCHER" to behaviour(Delivery.ATTACH, StatusBehaviour.STAY_DRAFT),
                BulkImageMatcher.SKU.name.lowercase() to behaviour(Delivery.ATTACH, StatusBehaviour.STAY_DRAFT),
            ),
        )

        val configs = resolver.resolve(brandToken)

        assertThat(configs.keys).containsExactlyInAnyOrderElementsOf(BulkImageMatcher.entries)
        assertThat(configs.values).containsOnly(DEFAULT_CONFIG)
    }

    @Test
    fun `should give the defaults for every matcher and log once when the read throws`() {
        every { settings.get(brandToken, BULK_IMAGE_MATCHER_BEHAVIOURS) } throws IllegalStateException("bad value")

        val configs = resolver.resolve(brandToken)

        assertThat(configs.keys).containsExactlyInAnyOrderElementsOf(BulkImageMatcher.entries)
        assertThat(configs.values).containsOnly(DEFAULT_CONFIG)
        assertThat(TestWarningAppender.takeEntries().map { it.message })
            .containsExactly("Failed to read BULK_IMAGE_MATCHER_BEHAVIOURS, using defaults")
    }

    @Test
    fun `should give the defaults without reading the map when the experiment is off`() {
        every { settings.get(brandToken, ENABLE_LLM_BULK_UPLOAD_AND_ACTIONS_261113) } returns false

        val configs = resolver.resolve(brandToken)

        assertThat(configs.keys).containsExactlyInAnyOrderElementsOf(BulkImageMatcher.entries)
        assertThat(configs.values).containsOnly(DEFAULT_CONFIG)
        verify(exactly = 0) { settings.get(brandToken, BULK_IMAGE_MATCHER_BEHAVIOURS) }
    }

    private fun givenBehaviours(behaviours: Map<String, BulkImageMatcherBehaviour>) {
        every { settings.get(brandToken, BULK_IMAGE_MATCHER_BEHAVIOURS) } returns behaviours
    }

    private fun behaviour(delivery: Delivery, statusBehaviour: StatusBehaviour): BulkImageMatcherBehaviour {
        return BulkImageMatcherBehaviour(delivery = delivery, statusBehaviour = statusBehaviour)
    }
}
