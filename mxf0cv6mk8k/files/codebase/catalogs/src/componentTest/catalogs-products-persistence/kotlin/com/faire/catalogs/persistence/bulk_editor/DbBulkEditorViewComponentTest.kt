package com.faire.catalogs.persistence.bulk_editor

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.bulk_editor.entities.DbBulkEditorView
import com.faire.catalogs.persistence.bulk_editor.entities.DbBulkEditorViewTable
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.BULK_PRODUCT_EDIT)
internal class DbBulkEditorViewComponentTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var factory: DbBulkEditorView.Factory

    @Test
    fun `create method can persist view with all fields correctly`() {
        val brandToken = Token.generate<BRAND>()
        val columnKeys = setOf("SKU", "PRICE", "INVENTORY")

        val saved = transactor.callPrimary { session ->
            factory.create(
                session = session,
                brandToken = brandToken,
                name = "My View",
                columnKeys = columnKeys,
            )
        }

        assertThat(saved.token).isNotNull()
        assertThat(saved.brandToken).isEqualTo(brandToken)
        assertThat(saved.name).isEqualTo("My View")
        assertThat(saved.columnKeys).containsExactlyInAnyOrderElementsOf(columnKeys)
        assertThat(saved.createdAt).isNotNull()
        assertThat(saved.updatedAt).isNotNull()

        transactor.callPrimaryReadOnly { session ->
            val loaded = session.createYawnCriteria(DbBulkEditorViewTable) { view ->
                addEq(view.token, saved.token)
            }.uniqueResult()!!
            assertThat(loaded.token).isEqualTo(saved.token)
            assertThat(loaded.brandToken).isEqualTo(brandToken)
            assertThat(loaded.name).isEqualTo("My View")
            assertThat(loaded.columnKeys).containsExactlyInAnyOrderElementsOf(columnKeys)
        }
    }

    @Test
    fun `updateName and updateColumnKeys method can persist changes correctly`() {
        val brandToken = Token.generate<BRAND>()

        val saved = transactor.callPrimary { session ->
            factory.create(
                session = session,
                brandToken = brandToken,
                name = "Original Name",
                columnKeys = setOf("SKU"),
            )
        }

        transactor.callPrimary { session ->
            val view = session.createYawnCriteria(DbBulkEditorViewTable) { v ->
                addEq(v.token, saved.token)
            }.uniqueResult()!!
            view.updateName("Updated Name")
            view.updateColumnKeys(setOf("PRICE", "INVENTORY"))
            session.update(view)
        }

        transactor.callPrimaryReadOnly { session ->
            val loaded = session.createYawnCriteria(DbBulkEditorViewTable) { view ->
                addEq(view.token, saved.token)
            }.uniqueResult()!!
            assertThat(loaded.name).isEqualTo("Updated Name")
            assertThat(loaded.columnKeys).containsExactlyInAnyOrder("PRICE", "INVENTORY")
            assertThat(loaded.brandToken).isEqualTo(brandToken)
        }
    }
}
