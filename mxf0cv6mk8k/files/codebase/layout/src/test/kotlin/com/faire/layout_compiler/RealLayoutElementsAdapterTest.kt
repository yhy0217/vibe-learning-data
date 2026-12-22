package com.faire.layout_compiler

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.UnimplementedLayoutCompilerContext
import com.faire.layout_compiler.layout_calculator.LayoutCalculatorContext
import com.faire.layout_compiler.producers.ViewLayoutProducerGraph
import com.faire.proto.data.ViewLayout
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.RETAILER_LAYOUT_ELEMENTS)
internal class RealLayoutElementsAdapterTest {
    private val sharedViewLayoutProducerGraph = mockk<ViewLayoutProducerGraph>()
    private val perCompilerViewLayoutProducerGraph = mockk<ViewLayoutProducerGraph>()
    private val layoutCalculatorContext = mockk<LayoutCalculatorContext>()
    private val sharedViewLayout = mockk<ViewLayout>()
    private val perCompilerViewLayout = mockk<ViewLayout>()

    @Test
    fun `getViewLayout falls back to the shared graph when no per-compiler graph is registered`() {
        val adapter = RealLayoutElementsAdapter(
            sharedViewLayoutProducerGraph = sharedViewLayoutProducerGraph,
            graphsByCompiler = mapOf(),
        )
        val context = UnimplementedLayoutCompilerContext()
            .setLayoutCompiler(mockk<LayoutCompiler<*>>(relaxed = true))

        every {
            sharedViewLayoutProducerGraph.produce(
                context = context,
                layoutCalculatorContext = layoutCalculatorContext,
                retrievalAndRankingDebugInfo = null,
                shouldComputeBrandRatings = true,
            )
        } returns sharedViewLayout

        val result = adapter.getViewLayout(context, layoutCalculatorContext)

        assertThat(result).isEqualTo(sharedViewLayout)
    }

    @Test
    fun `getViewLayout routes to the compiler's own graph when one is registered`() {
        val layoutCompiler = mockk<LayoutCompiler<*>>(relaxed = true)
        val adapter = RealLayoutElementsAdapter(
            sharedViewLayoutProducerGraph = sharedViewLayoutProducerGraph,
            graphsByCompiler = mapOf(layoutCompiler::class to perCompilerViewLayoutProducerGraph),
        )
        val context = UnimplementedLayoutCompilerContext()
            .setLayoutCompiler(layoutCompiler)

        every {
            perCompilerViewLayoutProducerGraph.produce(
                context = context,
                layoutCalculatorContext = layoutCalculatorContext,
                retrievalAndRankingDebugInfo = null,
                shouldComputeBrandRatings = true,
            )
        } returns perCompilerViewLayout

        val result = adapter.getViewLayout(context, layoutCalculatorContext)

        assertThat(result).isEqualTo(perCompilerViewLayout)
    }
}
