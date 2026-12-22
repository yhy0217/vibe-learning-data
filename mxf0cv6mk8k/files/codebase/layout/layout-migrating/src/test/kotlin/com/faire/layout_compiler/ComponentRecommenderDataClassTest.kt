package com.faire.layout_compiler

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout_compiler.layout_calculator.LayoutCalculatorContext
import com.faire.proto.data.Component
import com.faire.proto.data.LayoutElement
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import kotlin.reflect.KClass

@TagProductArea(ProductArea.SDUI)
internal class ComponentRecommenderDataClassTest {

    // Test 1: Direct implementor with concrete DATA type works via reflection
    @Test
    fun `getRecommenderDataClass returns correct type via reflection for direct implementor`() {
        val recommender = DirectConcreteDataRecommender()
        val dataClass = recommender.getRecommenderDataClass()

        assertThat(dataClass).isEqualTo(TestConcreteRecommenderData::class)
    }

    // Test 2: LayoutElementRecommender subclass returns LayoutElementRecommenderDataInterface via override
    @Test
    fun `getRecommenderDataClass returns LayoutElementRecommenderDataInterface for LayoutElementRecommender subclass`() {
        val recommender = TestLayoutElementRecommenderSubclass()
        val dataClass = recommender.getRecommenderDataClass()

        // Should return LayoutElementRecommenderData for deserialization (concrete class)
        assertThat(dataClass).isEqualTo(LayoutElementRecommenderData::class)
    }

    // Test 3: Explicit override takes precedence over reflection
    @Test
    fun `getRecommenderDataClass uses explicit override instead of reflection`() {
        val recommender = ExplicitOverrideRecommender()
        val dataClass = recommender.getRecommenderDataClass()

        // Even though the generic type is TestConcreteRecommenderData,
        // the explicit override returns AnotherConcreteRecommenderData
        assertThat(dataClass).isEqualTo(AnotherConcreteRecommenderData::class)
    }

    // Test 4: Multi-level inheritance works via reflection
    @Test
    fun `getRecommenderDataClass works through multi-level inheritance hierarchy`() {
        val recommender = MultiLevelInheritanceRecommender()
        val dataClass = recommender.getRecommenderDataClass()

        assertThat(dataClass).isEqualTo(TestConcreteRecommenderData::class)
    }

    // Test 5: Multiple different DATA types are correctly distinguished
    @Test
    fun `getRecommenderDataClass correctly distinguishes different DATA types`() {
        val recommender1 = DirectConcreteDataRecommender()
        val recommender2 = AnotherDataTypeRecommender()

        val dataClass1 = recommender1.getRecommenderDataClass()
        val dataClass2 = recommender2.getRecommenderDataClass()

        assertThat(dataClass1).isEqualTo(TestConcreteRecommenderData::class)
        assertThat(dataClass2).isEqualTo(AnotherConcreteRecommenderData::class)
        assertThat(dataClass1).isNotEqualTo(dataClass2)
    }

    // Test 6: Abstract base class with reflection works correctly
    @Test
    fun `getRecommenderDataClass works correctly for concrete class extending abstract base`() {
        val recommender = ConcreteFromAbstractRecommender()
        val dataClass = recommender.getRecommenderDataClass()

        assertThat(dataClass).isEqualTo(TestConcreteRecommenderData::class)
    }

    // Test 7: LayoutElementRecommender subclasses inherit correct override behavior
    @Test
    fun `nested LayoutElementRecommender subclasses inherit correct data class`() {
        val recommender = NestedLayoutElementRecommender()
        val dataClass = recommender.getRecommenderDataClass()

        // Should still return LayoutElementRecommenderData due to inherited override
        assertThat(dataClass).isEqualTo(LayoutElementRecommenderData::class)
    }

    // Test 8: GlobalComponentRecommender subinterface works via reflection
    @Test
    fun `getRecommenderDataClass works for GlobalComponentRecommender subinterface`() {
        val recommender = TestGlobalRecommender()
        val dataClass = recommender.getRecommenderDataClass()

        assertThat(dataClass).isEqualTo(TestConcreteRecommenderData::class)
    }

    // Test 9: IdentifierBasedComponentRecommender subinterface works via reflection
    @Test
    fun `getRecommenderDataClass works for IdentifierBasedComponentRecommender subinterface`() {
        val recommender = TestIdentifierBasedRecommender()
        val dataClass = recommender.getRecommenderDataClass()

        assertThat(dataClass).isEqualTo(AnotherConcreteRecommenderData::class)
    }

    // Test 10: Custom subinterface of ComponentRecommender works
    @Test
    fun `getRecommenderDataClass works for custom ComponentRecommender subinterface`() {
        val recommender = CustomSubinterfaceRecommender()
        val dataClass = recommender.getRecommenderDataClass()

        assertThat(dataClass).isEqualTo(TestConcreteRecommenderData::class)
    }

    // Test 11: Multi-level subinterface hierarchy (custom interface extending GlobalComponentRecommender)
    @Test
    fun `getRecommenderDataClass works through multi-level subinterface hierarchy`() {
        val recommender = DeepSubinterfaceRecommender()
        val dataClass = recommender.getRecommenderDataClass()

        assertThat(dataClass).isEqualTo(AnotherConcreteRecommenderData::class)
    }

    // Test 12: Abstract class implementing subinterface
    @Test
    fun `getRecommenderDataClass works for abstract class implementing subinterface`() {
        val recommender = ConcreteFromAbstractGlobalRecommender()
        val dataClass = recommender.getRecommenderDataClass()

        assertThat(dataClass).isEqualTo(TestConcreteRecommenderData::class)
    }

    // Test 13: Concrete class with complex hierarchy (interface -> abstract -> concrete)
    @Test
    fun `getRecommenderDataClass works through interface to abstract to concrete hierarchy`() {
        val recommender = ComplexHierarchyRecommender()
        val dataClass = recommender.getRecommenderDataClass()

        assertThat(dataClass).isEqualTo(AnotherConcreteRecommenderData::class)
    }

    // Test 14: Error case - unresolvable generic type parameter throws exception
    @Test
    fun `getRecommenderDataClass throws for unresolvable generic type parameter`() {
        val recommender = GenericTypeParameterRecommender<TestConcreteRecommenderData>()

        assertThatThrownBy { recommender.getRecommenderDataClass() }
            .isInstanceOf(IllegalStateException::class.java)
            .hasMessageContaining("Could not determine DATA type")
            .hasMessageContaining("generic type parameters cannot be resolved at runtime")
    }

    // Test 15: Different DATA and UPDATED types returns DATA (first type argument)
    @Test
    fun `getRecommenderDataClass returns DATA type when DATA and UPDATED differ`() {
        val recommender = DifferentDataAndUpdatedRecommender()
        val dataClass = recommender.getRecommenderDataClass()

        // Should return DATA (first type argument), not UPDATED (second type argument)
        assertThat(dataClass).isEqualTo(TestConcreteRecommenderData::class)
        assertThat(dataClass).isNotEqualTo(AnotherConcreteRecommenderData::class)
    }

    // Test 16: Kotlin object singleton works via reflection
    @Test
    fun `getRecommenderDataClass works for Kotlin object singleton`() {
        val dataClass = SingletonRecommender.getRecommenderDataClass()

        assertThat(dataClass).isEqualTo(TestConcreteRecommenderData::class)
    }

    // Tests for companion object getDataClassFor() - class-level variant used by LayoutRecommendersModule

    @Test
    fun `getDataClassFor returns same result as instance getRecommenderDataClass`() {
        val instanceResult = DirectConcreteDataRecommender().getRecommenderDataClass()
        val classResult = ComponentRecommender.getDataClassFor(DirectConcreteDataRecommender::class)

        assertThat(classResult).isEqualTo(instanceResult)
        assertThat(classResult).isEqualTo(TestConcreteRecommenderData::class)
    }

    @Test
    fun `getDataClassFor resolves RecommenderSeed for ComponentProducerRecommender subclass`() {
        val dataClass = ComponentRecommender.getDataClassFor(TestConcreteProducerRecommender::class)

        assertThat(dataClass).isEqualTo(RecommenderSeed::class)
    }

    @Test
    fun `getDataClassFor resolves concrete LayoutElementRecommenderData not the interface`() {
        // The DATA generic type of LayoutElementRecommender is LayoutElementRecommenderDataInterface
        // but getDataClassFor must return the concrete deserialization class LayoutElementRecommenderData
        // to match what the instance getRecommenderDataClass() returns.
        val dataClass = ComponentRecommender.getDataClassFor(TestLayoutElementRecommenderSubclass::class)
        val instanceResult = TestLayoutElementRecommenderSubclass().getRecommenderDataClass()

        assertThat(dataClass).isEqualTo(LayoutElementRecommenderData::class)
        assertThat(dataClass).isEqualTo(instanceResult)
    }
}

// Test Data Classes

private data class TestConcreteRecommenderData(
    override val identifier: String,
    override val recommenderClassName: String?,
    override val onClickEventName: String? = null,
    override val type: ComponentType? = null,
    val customField: String = "test",
) : RecommenderData

private data class AnotherConcreteRecommenderData(
    override val identifier: String,
    override val recommenderClassName: String?,
    override val onClickEventName: String? = null,
    override val type: ComponentType? = null,
    val anotherField: Int = 42,
) : RecommenderData

// Test Recommender Implementations

// Test 1: Direct implementor
private class DirectConcreteDataRecommender :
    ComponentRecommender<TestConcreteRecommenderData, TestConcreteRecommenderData> {
    override fun generate(
        context: LayoutCalculatorContext,
        identifier: String,
    ): List<TestConcreteRecommenderData>? = null

    override fun update(
        context: LayoutCompilerContext,
        data: TestConcreteRecommenderData,
    ): TestConcreteRecommenderData? = data

    override fun convert(
        context: LayoutCompilerContext,
        data: TestConcreteRecommenderData,
        batch: TileBatch,
    ): List<Component> = listOf()
    // Note: No explicit getRecommenderDataClass() override - uses reflection
}

// Test 2: LayoutElementRecommender subclass
private class TestLayoutElementRecommenderSubclass : LayoutElementRecommender() {
    override fun recommend(
        context: LayoutCalculatorContext,
        identifier: String?,
    ): List<LayoutElement> {
        return listOf()
    }
    // Inherits override from LayoutElementRecommender: returns LayoutElementRecommenderData::class
}

// Test 3: Explicit override
private class ExplicitOverrideRecommender :
    ComponentRecommender<TestConcreteRecommenderData, TestConcreteRecommenderData> {
    override fun generate(
        context: LayoutCalculatorContext,
        identifier: String,
    ): List<TestConcreteRecommenderData>? = null

    override fun update(
        context: LayoutCompilerContext,
        data: TestConcreteRecommenderData,
    ): TestConcreteRecommenderData? = data

    override fun convert(
        context: LayoutCompilerContext,
        data: TestConcreteRecommenderData,
        batch: TileBatch,
    ): List<Component> = listOf()

    // Explicitly override to return a different type
    @Suppress("UNCHECKED_CAST")
    override fun getRecommenderDataClass(): KClass<out TestConcreteRecommenderData> {
        return AnotherConcreteRecommenderData::class as KClass<out TestConcreteRecommenderData>
    }
}

// Test 4: Multi-level inheritance
private abstract class BaseTestRecommender :
    ComponentRecommender<TestConcreteRecommenderData, TestConcreteRecommenderData> {
    override fun generate(
        context: LayoutCalculatorContext,
        identifier: String,
    ): List<TestConcreteRecommenderData>? = null

    override fun update(
        context: LayoutCompilerContext,
        data: TestConcreteRecommenderData,
    ): TestConcreteRecommenderData? = data

    override fun convert(
        context: LayoutCompilerContext,
        data: TestConcreteRecommenderData,
        batch: TileBatch,
    ): List<Component> = listOf()
}

private class MultiLevelInheritanceRecommender : BaseTestRecommender()
// No explicit override - should use reflection through the hierarchy

// Test 5: Another data type
private class AnotherDataTypeRecommender :
    ComponentRecommender<AnotherConcreteRecommenderData, AnotherConcreteRecommenderData> {
    override fun generate(
        context: LayoutCalculatorContext,
        identifier: String,
    ): List<AnotherConcreteRecommenderData>? = null

    override fun update(
        context: LayoutCompilerContext,
        data: AnotherConcreteRecommenderData,
    ): AnotherConcreteRecommenderData? = data

    override fun convert(
        context: LayoutCompilerContext,
        data: AnotherConcreteRecommenderData,
        batch: TileBatch,
    ): List<Component> = listOf()
}

// Test 6: Concrete from abstract
private abstract class AbstractBaseRecommender :
    ComponentRecommender<TestConcreteRecommenderData, TestConcreteRecommenderData> {
    override fun generate(
        context: LayoutCalculatorContext,
        identifier: String,
    ): List<TestConcreteRecommenderData>? = null

    override fun update(
        context: LayoutCompilerContext,
        data: TestConcreteRecommenderData,
    ): TestConcreteRecommenderData? = data
}

private class ConcreteFromAbstractRecommender : AbstractBaseRecommender() {
    override fun convert(
        context: LayoutCompilerContext,
        data: TestConcreteRecommenderData,
        batch: TileBatch,
    ): List<Component> = listOf()
}

// Test 7: Nested LayoutElementRecommender
private abstract class MiddleLayoutElementRecommender : LayoutElementRecommender() {
    // Intermediate abstract class between LayoutElementRecommender and concrete implementation
}

private class NestedLayoutElementRecommender : MiddleLayoutElementRecommender() {
    override fun recommend(
        context: LayoutCalculatorContext,
        identifier: String?,
    ): List<LayoutElement> {
        return listOf()
    }
}

// Test 8: GlobalComponentRecommender implementation
private class TestGlobalRecommender :
    GlobalComponentRecommender<TestConcreteRecommenderData, TestConcreteRecommenderData> {
    override fun generate(context: LayoutCalculatorContext): List<TestConcreteRecommenderData>? = null

    override fun update(
        context: LayoutCompilerContext,
        data: TestConcreteRecommenderData,
    ): TestConcreteRecommenderData? = data

    override fun convert(
        context: LayoutCompilerContext,
        data: TestConcreteRecommenderData,
        batch: TileBatch,
    ): List<Component> = listOf()
    // No explicit getRecommenderDataClass() override - uses reflection through GlobalComponentRecommender
}

// Test 9: IdentifierBasedComponentRecommender implementation
private class TestIdentifierBasedRecommender :
    IdentifierBasedComponentRecommender<AnotherConcreteRecommenderData, AnotherConcreteRecommenderData> {
    override fun generate(
        context: LayoutCalculatorContext,
        identifier: String,
    ): List<AnotherConcreteRecommenderData>? = null

    override fun update(
        context: LayoutCompilerContext,
        data: AnotherConcreteRecommenderData,
    ): AnotherConcreteRecommenderData? = data

    override fun convert(
        context: LayoutCompilerContext,
        data: AnotherConcreteRecommenderData,
        batch: TileBatch,
    ): List<Component> = listOf()
    // No explicit override - uses reflection through IdentifierBasedComponentRecommender
}

// Test 10: Custom subinterface of ComponentRecommender
private interface CustomComponentRecommenderSubinterface<
    DATA : RecommenderData,
    UPDATED : RecommenderData,
    > : ComponentRecommender<DATA, UPDATED> {
    // Custom subinterface with no additional methods
}

private class CustomSubinterfaceRecommender :
    CustomComponentRecommenderSubinterface<TestConcreteRecommenderData, TestConcreteRecommenderData> {
    override fun generate(
        context: LayoutCalculatorContext,
        identifier: String,
    ): List<TestConcreteRecommenderData>? = null

    override fun update(
        context: LayoutCompilerContext,
        data: TestConcreteRecommenderData,
    ): TestConcreteRecommenderData? = data

    override fun convert(
        context: LayoutCompilerContext,
        data: TestConcreteRecommenderData,
        batch: TileBatch,
    ): List<Component> = listOf()
}

// Test 11: Multi-level subinterface (interface extending another subinterface)
private interface DeepSubinterface<
    DATA : RecommenderData,
    UPDATED : RecommenderData,
    > : GlobalComponentRecommender<DATA, UPDATED> {
    // Subinterface extending GlobalComponentRecommender
}

private class DeepSubinterfaceRecommender :
    DeepSubinterface<AnotherConcreteRecommenderData, AnotherConcreteRecommenderData> {
    override fun generate(context: LayoutCalculatorContext): List<AnotherConcreteRecommenderData>? = null

    override fun update(
        context: LayoutCompilerContext,
        data: AnotherConcreteRecommenderData,
    ): AnotherConcreteRecommenderData? = data

    override fun convert(
        context: LayoutCompilerContext,
        data: AnotherConcreteRecommenderData,
        batch: TileBatch,
    ): List<Component> = listOf()
}

// Test 12: Abstract class implementing subinterface
private abstract class AbstractGlobalRecommender :
    GlobalComponentRecommender<TestConcreteRecommenderData, TestConcreteRecommenderData> {
    override fun generate(context: LayoutCalculatorContext): List<TestConcreteRecommenderData>? = null

    override fun update(
        context: LayoutCompilerContext,
        data: TestConcreteRecommenderData,
    ): TestConcreteRecommenderData? = data
}

private class ConcreteFromAbstractGlobalRecommender : AbstractGlobalRecommender() {
    override fun convert(
        context: LayoutCompilerContext,
        data: TestConcreteRecommenderData,
        batch: TileBatch,
    ): List<Component> = listOf()
}

// Test 13: Complex hierarchy (interface -> abstract -> concrete)
private interface ComplexSubinterface<
    DATA : RecommenderData,
    UPDATED : RecommenderData,
    > : IdentifierBasedComponentRecommender<DATA, UPDATED>

private abstract class AbstractComplexRecommender :
    ComplexSubinterface<AnotherConcreteRecommenderData, AnotherConcreteRecommenderData> {
    override fun generate(
        context: LayoutCalculatorContext,
        identifier: String,
    ): List<AnotherConcreteRecommenderData>? = null

    override fun update(
        context: LayoutCompilerContext,
        data: AnotherConcreteRecommenderData,
    ): AnotherConcreteRecommenderData? = data
}

private class ComplexHierarchyRecommender : AbstractComplexRecommender() {
    override fun convert(
        context: LayoutCompilerContext,
        data: AnotherConcreteRecommenderData,
        batch: TileBatch,
    ): List<Component> = listOf()
}

// Test 14: Generic type parameter (unresolvable at runtime)
private class GenericTypeParameterRecommender<T : RecommenderData> : ComponentRecommender<T, T> {
    override fun generate(
        context: LayoutCalculatorContext,
        identifier: String,
    ): List<T>? = null

    override fun update(
        context: LayoutCompilerContext,
        data: T,
    ): T? = data

    override fun convert(
        context: LayoutCompilerContext,
        data: T,
        batch: TileBatch,
    ): List<Component> = listOf()
    // Reflection cannot resolve T at runtime - should fail
}

// Test 15: Different DATA and UPDATED types
private class DifferentDataAndUpdatedRecommender :
    ComponentRecommender<TestConcreteRecommenderData, AnotherConcreteRecommenderData> {
    override fun generate(
        context: LayoutCalculatorContext,
        identifier: String,
    ): List<TestConcreteRecommenderData>? = null

    override fun update(
        context: LayoutCompilerContext,
        data: TestConcreteRecommenderData,
    ): AnotherConcreteRecommenderData? = AnotherConcreteRecommenderData(
        identifier = data.identifier,
        recommenderClassName = data.recommenderClassName,
    )

    override fun convert(
        context: LayoutCompilerContext,
        data: AnotherConcreteRecommenderData,
        batch: TileBatch,
    ): List<Component> = listOf()
}

// Test 16: Kotlin object singleton
private object SingletonRecommender :
    ComponentRecommender<TestConcreteRecommenderData, TestConcreteRecommenderData> {
    override fun generate(
        context: LayoutCalculatorContext,
        identifier: String,
    ): List<TestConcreteRecommenderData>? = null

    override fun update(
        context: LayoutCompilerContext,
        data: TestConcreteRecommenderData,
    ): TestConcreteRecommenderData? = data

    override fun convert(
        context: LayoutCompilerContext,
        data: TestConcreteRecommenderData,
        batch: TileBatch,
    ): List<Component> = listOf()
}

// Companion test: ComponentProducerRecommender subclass
private class TestConcreteProducerRecommender : ComponentProducerRecommender<TestConcreteRecommenderData>() {
    override fun convert(
        context: LayoutCompilerContext,
        data: TestConcreteRecommenderData,
        batch: TileBatch,
    ): List<Component> = listOf()
}
