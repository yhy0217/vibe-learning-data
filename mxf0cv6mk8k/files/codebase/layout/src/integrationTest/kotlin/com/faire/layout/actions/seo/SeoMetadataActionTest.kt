package com.faire.layout.actions.seo

import com.faire.api.isBadRequest
import com.faire.api.isNotFound
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.home.OpenGraphMetadataClass.Companion.DEFAULT_TITLE_KEY
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestErrorAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.seo.SEOMetaDataResponse
import com.faire.layout.users.AnonymousUserTester
import com.faire.localization.StringTranslator
import com.faire.proto.languages.Language
import com.faire.seo.metrics.MetadataEndpointSurface
import com.faire.seo.metrics.MetadataGenericTitleMetric
import com.faire.seo.metrics.MetadataGenericTitleMetric.Labels.ENDPOINT_SURFACE
import com.faire.seo.metrics.MetadataGenericTitleMetric.Labels.IS_GENERIC_TITLE
import com.faire.seo.metrics.MetadataGenericTitleMetric.Labels.LANGUAGE
import com.faire.seo.metrics.MetadataGenericTitleMetric.Labels.PAGE_TYPE
import com.faire.seo.metrics.MetadataMissingWholesaleTitleMetric
import com.faire.seo.metrics.RobotMetaTagPageType
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource

@MiskTest(startService = true)
@TagProductArea(ProductArea.SEO)
internal class SeoMetadataActionTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var anonymousUserTesterFactory: AnonymousUserTester.Factory

    @Inject
    private lateinit var stringTranslator: StringTranslator

    private lateinit var anonymousUserTester: AnonymousUserTester

    @BeforeEach
    fun setUp() {
        anonymousUserTester = anonymousUserTesterFactory.create()
    }

    @ParameterizedTest
    @CsvSource(
        "product, p_example.json",
        "product, p_example:extra",
        "product, p_example&gsessionid=extra",
        "product, b_example",
        "brand, asset.jpg",
        "brand, b_example.json",
        "brand, p_example",
    )
    fun `malformed metadata path tokens return bad request without a token error`(entity: String, token: String) {
        assertThatThrownBy { metadata(entity, token) }.isBadRequest("Invalid ${entity}Token format")
        assertThat(TestErrorAppender.takeLastMessageContaining("Invalid token $token.")).isNull()
    }

    @Test
    fun `well formed metadata path tokens for missing entities return not found`() {
        assertThatThrownBy { metadata("product", Token.generate<PRODUCT>().id) }.isNotFound()
        assertThatThrownBy { metadata("brand", Token.generate<BRAND>().id) }.isNotFound()
    }

    @Test
    fun `search metadata records non-generic title metric`() {
        val response = anonymousUserTester.getDiscoverMetaData("candles")

        assertThat(response.title).isNotEqualTo(stringTranslator.get(DEFAULT_TITLE_KEY))
        assertThatMetric(MetadataGenericTitleMetric)
            .withLabels(
                IS_GENERIC_TITLE withValue false,
                PAGE_TYPE withValue RobotMetaTagPageType.DISCOVER,
                ENDPOINT_SURFACE withValue MetadataEndpointSurface.LAYOUT,
                LANGUAGE withValue Language.ENG,
            )
            .hasCountOf(1)
    }

    @Test
    fun `search metadata does not record missing wholesale metric when title contains wholesale`() {
        val response = anonymousUserTester.getDiscoverMetaData("candles")

        assertThat(response.title).containsIgnoringCase("wholesale")
        assertThatMetric(MetadataMissingWholesaleTitleMetric)
            .withLabels(
                MetadataMissingWholesaleTitleMetric.Labels.PAGE_TYPE withValue RobotMetaTagPageType.DISCOVER,
                MetadataMissingWholesaleTitleMetric.Labels.ENDPOINT_SURFACE withValue MetadataEndpointSurface.LAYOUT,
            )
            .recordedNoMetrics()
    }

    @Test
    fun `homepage metadata does not record metric`() {
        anonymousUserTester.getGeneralMetadata("")

        assertThatMetric(MetadataGenericTitleMetric)
            .withLabels(
                IS_GENERIC_TITLE withValue true,
                PAGE_TYPE withValue RobotMetaTagPageType.GENERAL,
                ENDPOINT_SURFACE withValue MetadataEndpointSurface.LAYOUT,
                LANGUAGE withValue Language.ENG,
            )
            .recordedNoMetrics()
    }

    @Test
    fun `homepage with slash does not record metric`() {
        anonymousUserTester.getGeneralMetadata("/")

        assertThatMetric(MetadataGenericTitleMetric)
            .withLabels(
                IS_GENERIC_TITLE withValue true,
                PAGE_TYPE withValue RobotMetaTagPageType.GENERAL,
                ENDPOINT_SURFACE withValue MetadataEndpointSurface.LAYOUT,
                LANGUAGE withValue Language.ENG,
            )
            .recordedNoMetrics()
    }

    @Test
    fun `category metadata does not record generic title metric for unknown path because it will redirect`() {
        val response = anonymousUserTester.getCategoryMetaData("definitely-not-a-real-category-12345")

        assertThat(response.title).isEqualTo(stringTranslator.get(DEFAULT_TITLE_KEY))
        assertThatMetric(MetadataGenericTitleMetric)
            .withLabels(
                IS_GENERIC_TITLE withValue true,
                PAGE_TYPE withValue RobotMetaTagPageType.CATEGORY,
                ENDPOINT_SURFACE withValue MetadataEndpointSurface.LAYOUT,
                LANGUAGE withValue Language.ENG,
            )
            .recordedNoMetrics()
    }

    private fun metadata(entity: String, token: String): SEOMetaDataResponse {
        return when (entity) {
            "product" -> anonymousUserTester.seoMetadataAction.getProductMetaData(token)
            "brand" -> anonymousUserTester.seoMetadataAction.getBrandMetaData(token)
            else -> error("Unknown metadata entity: $entity")
        }
    }
}
