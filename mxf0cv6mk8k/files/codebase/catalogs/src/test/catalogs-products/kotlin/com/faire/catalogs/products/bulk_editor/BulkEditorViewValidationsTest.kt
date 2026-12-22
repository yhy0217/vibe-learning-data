package com.faire.catalogs.products.bulk_editor

import com.faire.api.isBadRequest
import com.faire.api.isForbidden
import com.faire.catalogs.persistence.bulk_editor.entities.DbBulkEditorView
import com.faire.catalogs.persistence.bulk_editor.queries.BulkEditorViewQueries
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BULK_EDITOR_VIEW
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.KSessionCall
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BULK_PRODUCT_EDIT)
internal class BulkEditorViewValidationsTest {
    private val mockTransactor = mockk<Transactor>()
    private val mockSession = mockk<WriteSession>()
    private val service = BulkEditorViewService(
        transactor = mockTransactor,
        factory = mockk(),
        wireAdaptor = mockk(),
    )

    @BeforeEach
    fun setUp() {
        mockkObject(BulkEditorViewQueries)
        every<Any> { mockTransactor.callPrimary(any(), any()) } answers {
            secondArg<KSessionCall<Any>>().invoke(mockSession)
        }
    }

    @AfterEach
    fun tearDown() {
        unmockkObject(BulkEditorViewQueries)
    }

    @Test
    fun `requireNonEmptyColumnKeys throws bad request for empty list on create`() {
        assertThatThrownBy { service.createView(Token.generate(), "name", listOf()) }
            .isBadRequest()
            .hasMessageContaining("Must provide at least one column key to save a bulk editor view!")
    }

    @Test
    fun `requireNonEmptyColumnKeys throws bad request for empty list on update`() {
        val brandToken = Token.generate<BRAND>()
        val token = Token.generate<BULK_EDITOR_VIEW>()
        val view = mockk<DbBulkEditorView> {
            every { this@mockk.brandToken } returns brandToken
            every { this@mockk.name } returns "updatedName"
            every { this@mockk.columnKeys } returns setOf("SKU")
        }
        every { BulkEditorViewQueries.findByToken(mockSession, token) } returns view

        assertThatThrownBy { service.updateView(brandToken, token, "updatedName", listOf()) }
            .isBadRequest()
            .hasMessageContaining("Must provide at least one column key to update a bulk editor view!")
    }

    @Test
    fun `createView throws bad request when another view already has the same column keys`() {
        val brandToken = Token.generate<BRAND>()
        every { BulkEditorViewQueries.countByBrandToken(mockSession, brandToken) } returns 0L
        every { BulkEditorViewQueries.existsForBrandByName(mockSession, brandToken, "name") } returns false
        every { BulkEditorViewQueries.findAllByBrandToken(mockSession, brandToken) } returns listOf(
            mockk { every { columnKeys } returns setOf("SKU", "TITLE") },
        )

        assertThatThrownBy { service.createView(brandToken, "name", listOf("SKU", "TITLE")) }
            .isBadRequest()
            .hasMessageContaining("A view with the same columns already exists")
    }

    @Test
    fun `updateView throws bad request when another view already has the same column keys`() {
        val brandToken = Token.generate<BRAND>()
        val token = Token.generate<BULK_EDITOR_VIEW>()
        val view = mockk<DbBulkEditorView> {
            every { this@mockk.brandToken } returns brandToken
            every { this@mockk.name } returns "updatedName"
            every { this@mockk.columnKeys } returns setOf("SKU")
            every { this@mockk.token } returns token
        }
        every { BulkEditorViewQueries.findByToken(mockSession, token) } returns view
        every { BulkEditorViewQueries.findAllByBrandToken(mockSession, brandToken) } returns listOf(
            view,
            mockk {
                every { this@mockk.token } returns Token.generate<BULK_EDITOR_VIEW>()
                every { columnKeys } returns setOf("SKU", "TITLE")
            },
        )

        assertThatThrownBy { service.updateView(brandToken, token, "updatedName", listOf("SKU", "TITLE")) }
            .isBadRequest()
            .hasMessageContaining("A view with the same columns already exists")
    }

    @Test
    fun `createView throws bad request when brand already has a view with the same name`() {
        val brandToken = Token.generate<BRAND>()
        every { BulkEditorViewQueries.countByBrandToken(mockSession, brandToken) } returns 0L
        every { BulkEditorViewQueries.existsForBrandByName(mockSession, brandToken, "My View") } returns true

        assertThatThrownBy { service.createView(brandToken, "My View", listOf("SKU")) }
            .isBadRequest()
            .hasMessageContaining("Please choose a different name")
    }

    @Test
    fun `updateView throws bad request when updated name is already used by another view`() {
        val brandToken = Token.generate<BRAND>()
        val token = Token.generate<BULK_EDITOR_VIEW>()
        val view = mockk<DbBulkEditorView> {
            every { this@mockk.brandToken } returns brandToken
            every { this@mockk.name } returns "Original Name"
        }
        every { BulkEditorViewQueries.findByToken(mockSession, token) } returns view
        every { BulkEditorViewQueries.existsForBrandByName(mockSession, brandToken, "Taken Name") } returns true

        assertThatThrownBy { service.updateView(brandToken, token, "Taken Name", listOf("SKU")) }
            .isBadRequest()
            .hasMessageContaining("Please choose a different name")
    }

    @Test
    fun `createView throws bad request when brand has reached max saved views`() {
        val brandToken = Token.generate<BRAND>()
        every { BulkEditorViewQueries.countByBrandToken(mockSession, brandToken) } returns 20L

        assertThatThrownBy { service.createView(brandToken, "View", listOf("SKU")) }
            .isBadRequest()
            .hasMessageContaining("Cannot save more than 20 bulk editor views!")
    }

    @Test
    fun `requireBrandOwnership throws forbidden when brand does not match`() {
        val brandToken = Token.generate<BRAND>()
        val otherBrandToken = Token.generate<BRAND>()
        val token = Token.generate<BULK_EDITOR_VIEW>()
        val view = mockk<DbBulkEditorView> { every { this@mockk.brandToken } returns brandToken }
        every { BulkEditorViewQueries.findByToken(mockSession, token) } returns view

        assertThatThrownBy { service.deleteView(otherBrandToken, token) }
            .isForbidden()
            .hasMessageContaining("Bulk editor view does not belong to the given brand")
    }
}
