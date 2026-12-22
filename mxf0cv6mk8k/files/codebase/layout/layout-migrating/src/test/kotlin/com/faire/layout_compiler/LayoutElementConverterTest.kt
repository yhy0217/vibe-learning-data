package com.faire.layout_compiler

import com.faire.category.CategoryTree
import com.faire.common.RetailerToken
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.GenericServerDrivenLayoutConverter
import com.faire.layout.LayoutElementOrSduiComponent
import com.faire.layout.UnimplementedLayoutCompilerContext
import com.faire.proto.data.Component
import com.faire.proto.data.ComponentLoggingData
import com.faire.proto.data.LayoutElement
import io.mockk.every
import io.mockk.mockk
import misk.scope.ActionScoped
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.SDUI)
internal class LayoutElementConverterTest {

    /**
     * Test context that provides a mocked navigationTree to avoid NotImplementedError
     */
    private class TestLayoutCompilerContext(
        private val mockNavigationTree: CategoryTree,
    ) : UnimplementedLayoutCompilerContext() {
        override val navigationTree: CategoryTree
            get() = mockNavigationTree
    }

    private fun createTestComponent(id: String, componentName: String = "TestComponent"): Component {
        return Component(
            id = id,
            loggingData = ComponentLoggingData(
                componentName = componentName,
                componentPosition = 0,
            ),
        )
    }

    @Test
    fun `getFirstOrNullConvertedComponents returns first component when single component returned`() {
        val mockRetailerTokenProvider = mockk<ActionScopedOptional<RetailerToken>>()
        val mockGenericConverter = mockk<GenericServerDrivenLayoutConverter>()
        val mockContextProvider = mockk<ActionScoped<LayoutCompilerContext>>()
        val mockNavigationTree = mockk<CategoryTree>()
        val mockContext = TestLayoutCompilerContext(mockNavigationTree)

        every { mockRetailerTokenProvider.getIfInScope() } returns null
        every { mockContextProvider.get() } returns mockContext

        val testComponent = createTestComponent("test-component-1")
        every {
            mockGenericConverter.convertToSduiComponents(
                layoutElementOrSduiComponents = any(),
                requestId = any(),
                retailerToken = any(),
                navigationTree = mockNavigationTree,
            )
        } returns listOf(testComponent)

        val converter = LayoutElementConverter(
            retailerTokenProvider = mockRetailerTokenProvider,
            genericServerDrivenLayoutConverter = mockGenericConverter,
            contextProvider = mockContextProvider,
        )

        val layoutElement = LayoutElement(mainText = "Test")
        val result = converter.getFirstOrNullConvertedComponents(
            layoutElementOrSduiComponents = listOf(LayoutElementOrSduiComponent(layoutElement = layoutElement)),
            requestId = "test-request-id",
        )

        // Verify result is returned correctly
        assertThat(result).isNotNull()
        // Note: ID is overwritten by fillComponentIdentifiers with a random UUID
        // So we verify other properties instead
        assertThat(result?.loggingData?.componentName).isEqualTo("TestComponent")
        assertThat(result?.loggingData?.componentPosition).isEqualTo(1) // fillComponentIdentifiers sets position to index+1
    }

    @Test
    fun `getFirstOrNullConvertedComponents returns first component when multiple components returned`() {
        val mockRetailerTokenProvider = mockk<ActionScopedOptional<RetailerToken>>()
        val mockGenericConverter = mockk<GenericServerDrivenLayoutConverter>()
        val mockContextProvider = mockk<ActionScoped<LayoutCompilerContext>>()
        val mockNavigationTree = mockk<CategoryTree>()
        val mockContext = TestLayoutCompilerContext(mockNavigationTree)

        every { mockRetailerTokenProvider.getIfInScope() } returns null
        every { mockContextProvider.get() } returns mockContext

        val component1 = createTestComponent("component-1", "Component1")
        val component2 = createTestComponent("component-2", "Component2")
        val component3 = createTestComponent("component-3", "Component3")

        every {
            mockGenericConverter.convertToSduiComponents(
                layoutElementOrSduiComponents = any(),
                requestId = any(),
                retailerToken = any(),
                navigationTree = mockNavigationTree,
            )
        } returns listOf(component1, component2, component3)

        val converter = LayoutElementConverter(
            retailerTokenProvider = mockRetailerTokenProvider,
            genericServerDrivenLayoutConverter = mockGenericConverter,
            contextProvider = mockContextProvider,
        )

        val layoutElement = LayoutElement(mainText = "Test")
        val result = converter.getFirstOrNullConvertedComponents(
            layoutElementOrSduiComponents = listOf(LayoutElementOrSduiComponent(layoutElement = layoutElement)),
            requestId = "test-request-id",
        )

        // Verify first component is returned
        assertThat(result).isNotNull()
        assertThat(result?.loggingData?.componentName).isEqualTo("Component1")
        assertThat(result?.loggingData?.componentPosition).isEqualTo(1)
    }

    @Test
    fun `getFirstOrNullConvertedComponents returns null when conversion results in empty list`() {
        val mockRetailerTokenProvider = mockk<ActionScopedOptional<RetailerToken>>()
        val mockGenericConverter = mockk<GenericServerDrivenLayoutConverter>()
        val mockContextProvider = mockk<ActionScoped<LayoutCompilerContext>>()
        val mockNavigationTree = mockk<CategoryTree>()
        val mockContext = TestLayoutCompilerContext(mockNavigationTree)

        every { mockRetailerTokenProvider.getIfInScope() } returns null
        every { mockContextProvider.get() } returns mockContext

        every {
            mockGenericConverter.convertToSduiComponents(
                layoutElementOrSduiComponents = any(),
                requestId = any(),
                retailerToken = any(),
                navigationTree = mockNavigationTree,
            )
        } returns listOf()

        val converter = LayoutElementConverter(
            retailerTokenProvider = mockRetailerTokenProvider,
            genericServerDrivenLayoutConverter = mockGenericConverter,
            contextProvider = mockContextProvider,
        )

        val layoutElement = LayoutElement(mainText = "Test")
        val result = converter.getFirstOrNullConvertedComponents(
            layoutElementOrSduiComponents = listOf(LayoutElementOrSduiComponent(layoutElement = layoutElement)),
            requestId = "test-request-id",
        )

        assertThat(result).isNull()
    }

    @Test
    fun `getFirstOrNullConvertedComponents returns null when input list is empty`() {
        val mockRetailerTokenProvider = mockk<ActionScopedOptional<RetailerToken>>()
        val mockGenericConverter = mockk<GenericServerDrivenLayoutConverter>()
        val mockContextProvider = mockk<ActionScoped<LayoutCompilerContext>>()
        val mockNavigationTree = mockk<CategoryTree>()
        val mockContext = TestLayoutCompilerContext(mockNavigationTree)

        every { mockRetailerTokenProvider.getIfInScope() } returns null
        every { mockContextProvider.get() } returns mockContext

        val converter = LayoutElementConverter(
            retailerTokenProvider = mockRetailerTokenProvider,
            genericServerDrivenLayoutConverter = mockGenericConverter,
            contextProvider = mockContextProvider,
        )

        val result = converter.getFirstOrNullConvertedComponents(
            layoutElementOrSduiComponents = listOf(),
            requestId = "test-request-id",
        )

        assertThat(result).isNull()
    }

    @Test
    fun `getFirstOrNullConvertedComponents uses retailer token from provider`() {
        val mockRetailerTokenProvider = mockk<ActionScopedOptional<RetailerToken>>()
        val mockGenericConverter = mockk<GenericServerDrivenLayoutConverter>()
        val mockContextProvider = mockk<ActionScoped<LayoutCompilerContext>>()
        val mockNavigationTree = mockk<CategoryTree>()
        val mockContext = TestLayoutCompilerContext(mockNavigationTree)
        val mockRetailerToken = mockk<Token<TokenType.RETAILER>>()

        every { mockRetailerTokenProvider.getIfInScope() } returns RetailerToken(mockRetailerToken)
        every { mockContextProvider.get() } returns mockContext

        val testComponent = createTestComponent("test-component")
        every {
            mockGenericConverter.convertToSduiComponents(
                layoutElementOrSduiComponents = any(),
                requestId = "test-request",
                retailerToken = mockRetailerToken,
                navigationTree = mockNavigationTree,
            )
        } returns listOf(testComponent)

        val converter = LayoutElementConverter(
            retailerTokenProvider = mockRetailerTokenProvider,
            genericServerDrivenLayoutConverter = mockGenericConverter,
            contextProvider = mockContextProvider,
        )

        val layoutElement = LayoutElement(mainText = "Test")
        val inputList = listOf(LayoutElementOrSduiComponent(layoutElement = layoutElement))

        val result = converter.getFirstOrNullConvertedComponents(
            layoutElementOrSduiComponents = inputList,
            requestId = "test-request",
        )

        // Verify result is returned correctly when retailer token is present
        assertThat(result).isNotNull()
        assertThat(result?.loggingData?.componentPosition).isEqualTo(1)
    }

    @Test
    fun `getConvertedComponents returns all components with proper identifiers`() {
        val mockRetailerTokenProvider = mockk<ActionScopedOptional<RetailerToken>>()
        val mockGenericConverter = mockk<GenericServerDrivenLayoutConverter>()
        val mockContextProvider = mockk<ActionScoped<LayoutCompilerContext>>()
        val mockNavigationTree = mockk<CategoryTree>()
        val mockContext = TestLayoutCompilerContext(mockNavigationTree)

        every { mockRetailerTokenProvider.getIfInScope() } returns null
        every { mockContextProvider.get() } returns mockContext

        val component1 = createTestComponent("component-1", "Component1")
        val component2 = createTestComponent("component-2", "Component2")
        val component3 = createTestComponent("component-3", "Component3")

        every {
            mockGenericConverter.convertToSduiComponents(
                layoutElementOrSduiComponents = any(),
                requestId = any(),
                retailerToken = any(),
                navigationTree = mockNavigationTree,
            )
        } returns listOf(component1, component2, component3)

        val converter = LayoutElementConverter(
            retailerTokenProvider = mockRetailerTokenProvider,
            genericServerDrivenLayoutConverter = mockGenericConverter,
            contextProvider = mockContextProvider,
        )

        val layoutElement = LayoutElement(mainText = "Test")
        val result = converter.getConvertedComponents(
            layoutElementOrSduiComponents = listOf(LayoutElementOrSduiComponent(layoutElement = layoutElement)),
            requestId = "test-request-id",
        )

        // Verify all components are returned with proper identifiers filled
        assertThat(result).hasSize(3)
        assertThat(result[0].loggingData?.componentName).isEqualTo("Component1")
        assertThat(result[0].loggingData?.componentPosition).isEqualTo(1)
        assertThat(result[1].loggingData?.componentName).isEqualTo("Component2")
        assertThat(result[1].loggingData?.componentPosition).isEqualTo(2)
        assertThat(result[2].loggingData?.componentName).isEqualTo("Component3")
        assertThat(result[2].loggingData?.componentPosition).isEqualTo(3)

        // Verify all IDs are filled (not the original IDs)
        for (component in result) {
            assertThat(component.id).isNotEmpty()
            assertThat(component.id).matches("[0-9a-f-]{36}") // UUID format
        }
    }

    @Test
    fun `getConvertedComponents returns empty list when conversion results in empty list`() {
        val mockRetailerTokenProvider = mockk<ActionScopedOptional<RetailerToken>>()
        val mockGenericConverter = mockk<GenericServerDrivenLayoutConverter>()
        val mockContextProvider = mockk<ActionScoped<LayoutCompilerContext>>()
        val mockNavigationTree = mockk<CategoryTree>()
        val mockContext = TestLayoutCompilerContext(mockNavigationTree)

        every { mockRetailerTokenProvider.getIfInScope() } returns null
        every { mockContextProvider.get() } returns mockContext

        every {
            mockGenericConverter.convertToSduiComponents(
                layoutElementOrSduiComponents = any(),
                requestId = any(),
                retailerToken = any(),
                navigationTree = mockNavigationTree,
            )
        } returns listOf()

        val converter = LayoutElementConverter(
            retailerTokenProvider = mockRetailerTokenProvider,
            genericServerDrivenLayoutConverter = mockGenericConverter,
            contextProvider = mockContextProvider,
        )

        val layoutElement = LayoutElement(mainText = "Test")
        val result = converter.getConvertedComponents(
            layoutElementOrSduiComponents = listOf(LayoutElementOrSduiComponent(layoutElement = layoutElement)),
            requestId = "test-request-id",
        )

        assertThat(result).isEmpty()
    }

    @Test
    fun `getConvertedComponents handles multiple layout elements`() {
        val mockRetailerTokenProvider = mockk<ActionScopedOptional<RetailerToken>>()
        val mockGenericConverter = mockk<GenericServerDrivenLayoutConverter>()
        val mockContextProvider = mockk<ActionScoped<LayoutCompilerContext>>()
        val mockNavigationTree = mockk<CategoryTree>()
        val mockContext = TestLayoutCompilerContext(mockNavigationTree)
        val mockRetailerToken = mockk<Token<TokenType.RETAILER>>()

        every { mockRetailerTokenProvider.getIfInScope() } returns RetailerToken(mockRetailerToken)
        every { mockContextProvider.get() } returns mockContext

        val component1 = createTestComponent("comp-1", "FirstComponent")
        val component2 = createTestComponent("comp-2", "SecondComponent")

        every {
            mockGenericConverter.convertToSduiComponents(
                layoutElementOrSduiComponents = any(),
                requestId = any(),
                retailerToken = mockRetailerToken,
                navigationTree = mockNavigationTree,
            )
        } returns listOf(component1, component2)

        val converter = LayoutElementConverter(
            retailerTokenProvider = mockRetailerTokenProvider,
            genericServerDrivenLayoutConverter = mockGenericConverter,
            contextProvider = mockContextProvider,
        )

        val layoutElement1 = LayoutElement(mainText = "Test1")
        val layoutElement2 = LayoutElement(mainText = "Test2")
        val result = converter.getConvertedComponents(
            layoutElementOrSduiComponents = listOf(
                LayoutElementOrSduiComponent(layoutElement = layoutElement1),
                LayoutElementOrSduiComponent(layoutElement = layoutElement2),
            ),
            requestId = "test-request-id",
        )

        // With flatMap, each layout element can produce multiple components
        // In this test, we expect 4 components (2 per layout element)
        assertThat(result).hasSize(4)

        // Verify positions are sequential across all converted components
        for ((index, component) in result.withIndex()) {
            assertThat(component.loggingData?.componentPosition).isEqualTo(index + 1)
        }
    }

    @Test
    fun `getConvertedComponents isolates a recommender that throws during conversion`() {
        val mockRetailerTokenProvider = mockk<ActionScopedOptional<RetailerToken>>()
        val mockGenericConverter = mockk<GenericServerDrivenLayoutConverter>()
        val mockContextProvider = mockk<ActionScoped<LayoutCompilerContext>>()
        val mockContext = mockk<LayoutCompilerContext>(relaxed = true)

        every { mockRetailerTokenProvider.getIfInScope() } returns null
        every { mockContextProvider.get() } returns mockContext

        val throwingRecommender = mockk<LayoutElementRecommender>()
        every { throwingRecommender.convertToComponent(any(), any()) } throws RuntimeException("boom")
        every { throwingRecommender.getRecommenderProductArea() } returns ProductArea.RETAILER_LAYOUT_ELEMENTS
        every { mockContext.recommenderByClassName } returns mapOf("ThrowingRecommender" to throwingRecommender)

        val converter = LayoutElementConverter(
            retailerTokenProvider = mockRetailerTokenProvider,
            genericServerDrivenLayoutConverter = mockGenericConverter,
            contextProvider = mockContextProvider,
        )

        val layoutElement = LayoutElement(mainText = "Test", recommenderClassName = "ThrowingRecommender")
        val result = converter.getConvertedComponents(
            layoutElementOrSduiComponents = listOf(LayoutElementOrSduiComponent(layoutElement = layoutElement)),
            requestId = "test-request-id",
        )

        // The throwing recommender contributes no components, and nothing propagates up.
        assertThat(result).isEmpty()
    }
}
