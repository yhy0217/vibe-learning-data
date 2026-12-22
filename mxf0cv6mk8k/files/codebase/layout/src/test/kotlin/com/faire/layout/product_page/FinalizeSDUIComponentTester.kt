package com.faire.layout.product_page

import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import io.mockk.every
import io.mockk.mockk

/**
 * Test helper class for testing finalizeSDUIComponent functionality across different recommenders.
 * Provides common test scenarios and assertion logic to reduce code duplication.
 */
@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class FinalizeSDUIComponentTester(
    private val mockActionScopedRequestInformation: ActionScopedOptional<RequestInformation>,
) {
    /**
     * Sets up the test context with the specified mobile app flag.
     */
    fun setupTestContext(isMobileApp: Boolean): RequestInformation {
        val mockRequestInformation = mockk<RequestInformation>()
        every { mockRequestInformation.isMobileApp } returns isMobileApp
        every { mockActionScopedRequestInformation.getIfInScope() } returns mockRequestInformation
        return mockRequestInformation
    }
}
