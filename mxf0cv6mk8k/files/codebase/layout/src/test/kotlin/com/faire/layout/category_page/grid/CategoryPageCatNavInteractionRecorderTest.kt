package com.faire.layout.category_page.grid

import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.layout.LayoutSetting.SDUI_BROWSE_DATA_LOGGING_PARALLELIZE
import com.faire.search.ProductCatNavApiInteractionRecorder
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.jupiter.api.Test
import java.util.concurrent.ExecutorService

private const val CATEGORY = "women|apparel|outerwear"

@TagProductArea(ProductArea.RETAILER_LAYOUT_ELEMENTS)
internal class CategoryPageCatNavInteractionRecorderTest {
    private val productCatNavApiInteractionRecorder = mockk<ProductCatNavApiInteractionRecorder>(relaxed = true)
    private val settings = mockk<Settings> { every { get(SDUI_BROWSE_DATA_LOGGING_PARALLELIZE) } returns false }
    private val requestInformation = mockk<RequestInformation>()
    private val actionScopedRequestInformation = mockk<ActionScopedOptional<RequestInformation>> {
        every { getIfInScope() } returns requestInformation
    }

    private val recorder = CategoryPageCatNavInteractionRecorder(
        productCatNavApiInteractionRecorder = productCatNavApiInteractionRecorder,
        settings = settings,
        executor = mockk<ExecutorService>(),
        actionScopedRequestInformation = actionScopedRequestInformation,
    )

    @Test
    fun `records catnav interactions`() {
        every { requestInformation.isPerfDarkReads } returns false

        recorder.record(categoryPathIdentifier = CATEGORY, pageNumber = 1L, filterKeys = listOf())

        verify {
            productCatNavApiInteractionRecorder.recordInteractions(
                categoryPathIdentifier = CATEGORY,
                pageNumber = 1L,
                filterKeys = listOf(),
                productTokenToBrandToken = mapOf(),
                promotedProductsIndices = listOf(),
                productTokens = listOf(),
                parallelExecutor = null,
            )
        }
    }

    @Test
    fun `skips recording on dark reads`() {
        every { requestInformation.isPerfDarkReads } returns true

        recorder.record(categoryPathIdentifier = CATEGORY, pageNumber = 1L, filterKeys = listOf())

        verify(exactly = 0) { productCatNavApiInteractionRecorder.recordInteractions(any(), any(), any(), any(), any(), any(), any()) }
    }
}
