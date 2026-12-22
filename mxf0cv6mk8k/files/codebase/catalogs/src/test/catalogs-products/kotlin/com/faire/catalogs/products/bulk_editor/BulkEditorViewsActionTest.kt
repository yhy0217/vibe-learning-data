package com.faire.catalogs.products.bulk_editor

import com.faire.api.isBadRequest
import com.faire.catalogs.products.bulk_editor.endpoint.BulkEditorViewsAction
import com.faire.catalogs.proto.CreateBulkEditorViewRequest
import com.faire.catalogs.proto.UpdateBulkEditorViewRequest
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.CoreSessionData
import com.faire.core.session.SessionDataProvider
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BULK_PRODUCT_EDIT)
internal class BulkEditorViewsActionTest {
    private val sessionDataProvider = mockk<SessionDataProvider>()
    private val bulkEditorViewService = mockk<BulkEditorViewService>()
    private val action = BulkEditorViewsAction(sessionDataProvider, bulkEditorViewService)

    private val brandToken = Token.generate<BRAND>()

    @BeforeEach
    fun setUp() {
        every { sessionDataProvider.getOrThrow() } returns mockk<CoreSessionData> {
            every { isUserOf(any()) } returns true
        }
    }

    @Test
    fun `createView throws bad request when name is null`() {
        assertThatThrownBy {
            action.createView(
                brandTokenString = brandToken.id,
                request = CreateBulkEditorViewRequest(name = null, columnKeys = listOf("SKU")),
            )
        }.isBadRequest("Name is required to create a bulk editor view.")
    }

    @Test
    fun `updateView throws bad request when updatedName is null`() {
        assertThatThrownBy {
            action.updateView(
                brandTokenString = brandToken.id,
                request = UpdateBulkEditorViewRequest(updatedName = null, updatedColumnKeys = listOf("SKU")),
            )
        }.isBadRequest("Name is required to update a bulk editor view.")
    }

    @Test
    fun `createView throws bad request when column keys are empty`() {
        assertThatThrownBy {
            action.createView(
                brandTokenString = brandToken.id,
                request = CreateBulkEditorViewRequest(name = "My View", columnKeys = listOf()),
            )
        }.isBadRequest("Column keys are required to create a bulk editor view.")
    }

    @Test
    fun `updateView throws bad request when updated column keys are empty`() {
        assertThatThrownBy {
            action.updateView(
                brandTokenString = brandToken.id,
                request = UpdateBulkEditorViewRequest(updatedName = "My View", updatedColumnKeys = listOf()),
            )
        }.isBadRequest("Column keys are required to update a bulk editor view.")
    }
}
