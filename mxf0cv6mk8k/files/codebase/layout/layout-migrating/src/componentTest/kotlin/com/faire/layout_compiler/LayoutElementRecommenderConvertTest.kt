package com.faire.layout_compiler

import com.faire.core.cache.FakeWireCache
import com.faire.core.cache.WireCache
import com.faire.core.localization.TestStringTranslatorModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.session.ActionScopedHttpServletRequestModule
import com.faire.core.session.ActionScopedRequestInformationModule
import com.faire.core.session.TestSessionDataProviderModule
import com.faire.layout.CoreLayoutModule
import com.faire.layout.TestActionScopedLayoutRetailerModule
import com.faire.layout.UnimplementedLayoutCompilerContext
import com.faire.layout_compiler.layout_calculator.LayoutCalculatorContext
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.LayoutElement.Type.IN_PAGE_IMAGE
import com.faire.settings.DefaultSettingsModule
import com.faire.test.FaireTestRule
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.junit.Rule
import org.junit.Test

/**
 * Component tests for [LayoutElementRecommender.convert] method,
 * specifically testing the convertToLegacyLayoutElementComponents flag behavior.
 */
@TagProductArea(ProductArea.SDUI)
internal class LayoutElementRecommenderConvertTest {
    @get:Rule
    val rule = FaireTestRule.Builder()
        .extraModules(
            TestLayoutElementEnricherModule,
            DefaultSettingsModule(),
            TestStringTranslatorModule,
            ActionScopedRequestInformationModule,
            ActionScopedHttpServletRequestModule,
            TestSessionDataProviderModule(),
            object : KAbstractModule() {
                override fun configure() {
                    bind<WireCache>().to<FakeWireCache>()
                    install(CoreLayoutModule)
                    install(TestActionScopedLayoutRetailerModule)
                }
            },
        )
        .build()

    @Inject
    private lateinit var convertRecommender: TestConvertRecommender

    @Test
    fun `convert with convertToLegacyLayoutElementComponents true returns Component with layoutElement field set`() {
        val layoutElement = LayoutElement(
            type = IN_PAGE_IMAGE,
            mainText = "Test Button",
            onClickEventName = "test_click_event",
        )
        val data = LayoutElementRecommenderData(
            layoutElement = layoutElement,
            layoutElementIdentifier = "test_id",
            layoutElementRecommenderClassName = "TestConvertRecommender",
        )
        val context = UnimplementedLayoutCompilerContext()
            .setConvertToLegacyLayoutElementComponents(true)

        val result = convertRecommender.convert(context, data, TileBatch.EMPTY)

        assertThat(result).hasSize(1)
        val component = result.first()
        assertThat(component.layoutElement).isNotNull()
        assertThat(component.layoutElement!!.type).isEqualTo(IN_PAGE_IMAGE)
        assertThat(component.layoutElement!!.mainText).isEqualTo("Test Button")
        assertThat(component.layoutElement!!.onClickEventName).isEqualTo("test_click_event")
    }

    @Test
    fun `convert with convertToLegacyLayoutElementComponents true preserves all layoutElement fields`() {
        val layoutElement = LayoutElement(
            type = LayoutElement.Type.PRODUCT_TILE_CAROUSEL,
            mainText = "Featured Products",
            ctaText = "Shop All",
            tokens = listOf("p_123", "p_456", "p_789"),
            onClickEventName = "featured_products_carousel",
            secondaryIdentifier = "home-decor",
        )
        val data = LayoutElementRecommenderData(
            layoutElement = layoutElement,
            layoutElementIdentifier = "test_id",
            layoutElementRecommenderClassName = "TestConvertRecommender",
        )
        val context = UnimplementedLayoutCompilerContext()
            .setConvertToLegacyLayoutElementComponents(true)

        val result = convertRecommender.convert(context, data, TileBatch.EMPTY)

        assertThat(result).hasSize(1)
        val returnedLayoutElement = result.first().layoutElement!!
        assertThat(returnedLayoutElement.type).isEqualTo(LayoutElement.Type.PRODUCT_TILE_CAROUSEL)
        assertThat(returnedLayoutElement.mainText).isEqualTo("Featured Products")
        assertThat(returnedLayoutElement.ctaText).isEqualTo("Shop All")
        assertThat(returnedLayoutElement.tokens).containsExactly("p_123", "p_456", "p_789")
        assertThat(returnedLayoutElement.onClickEventName).isEqualTo("featured_products_carousel")
        assertThat(returnedLayoutElement.secondaryIdentifier).isEqualTo("home-decor")
    }

    @Test
    fun `convert with convertToLegacyLayoutElementComponents true sets up logging data correctly`() {
        val layoutElement = LayoutElement(
            type = IN_PAGE_IMAGE,
            mainText = "Test",
            onClickEventName = "test_event",
            secondaryIdentifier = "test_category",
        )
        val data = LayoutElementRecommenderData(
            layoutElement = layoutElement,
            layoutElementIdentifier = "test_id",
            layoutElementRecommenderClassName = "TestConvertRecommender",
        )
        val context = UnimplementedLayoutCompilerContext()
            .setConvertToLegacyLayoutElementComponents(true)
            .setRequestId("test-request-123")

        val result = convertRecommender.convert(context, data, TileBatch.EMPTY)

        val loggingData = result.first().loggingData
        assertThat(loggingData).isNotNull()
        assertThat(loggingData!!.componentType).isEqualTo(IN_PAGE_IMAGE.name)
        assertThat(loggingData.componentName).isEqualTo("test_event")
        assertThat(loggingData.componentInstanceIdentifier).isEqualTo("test_category")
        assertThat(loggingData.requestId).isEqualTo("test-request-123")
    }
}

/**
 * Simple test recommender for testing convert behavior.
 */
internal class TestConvertRecommender @Inject constructor() : LayoutElementRecommender() {
    override fun recommend(context: LayoutCalculatorContext, identifier: String?): List<LayoutElement> {
        return listOf()
    }
}
