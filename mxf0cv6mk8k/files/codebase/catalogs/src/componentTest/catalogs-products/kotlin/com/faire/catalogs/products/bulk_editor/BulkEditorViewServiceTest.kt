package com.faire.catalogs.products.bulk_editor

import com.faire.catalogs.persistence.bulk_editor.entities.DbBulkEditorView
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BULK_EDITOR_VIEW
import com.faire.common.toToken
import com.faire.core.cache.UncachedWireAdapter
import com.faire.core.cache.WireAdapter
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.misk.common.BaseFaireMiskTestModule
import com.faire.persistence.DbDisplayableEntity
import com.faire.persistence.DbEntity
import com.faire.persistence.DbImageEntity
import com.faire.persistence.DisplayableEntityFinder
import com.faire.persistence.TestCockroachDbModule
import com.faire.persistence.inject.AbstractEntitiesModule
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import misk.web.WebConfig
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import kotlin.reflect.KClass

private const val CATALOGS_APP_NAME = "catalogs"

private object BulkEditorViewServiceTestModule : KAbstractModule() {
    override fun configure() {
        install(
            BaseFaireMiskTestModule(
                serviceName = CATALOGS_APP_NAME,
                webConfig = WebConfig(port = 0),
                installSettings = true,
                installNoopStringTranslator = true,
            ),
        )
        install(TestCockroachDbModule(CATALOGS_APP_NAME))
        install(BulkEditorViewServicePersistenceModule)
        bindSet<DisplayableEntityFinder<DbDisplayableEntity<DbImageEntity>, DbImageEntity>>()

        bind<WireAdapter>().to<UncachedWireAdapter>()
    }
}

private object BulkEditorViewServicePersistenceModule : AbstractEntitiesModule() {
    override val entities: Set<KClass<out DbEntity>> = setOf(DbBulkEditorView::class)

    override val entityTokenTypes: Map<TokenType, KClass<out DbEntity>> = mapOf(
        BULK_EDITOR_VIEW to DbBulkEditorView::class,
    )
}

@MiskTest(startService = false)
@TagProductArea(ProductArea.BULK_PRODUCT_EDIT)
internal class BulkEditorViewServiceTest {
    @MiskTestModule
    private val module = BulkEditorViewServiceTestModule

    @Inject
    private lateinit var service: BulkEditorViewService

    @Test
    fun `getViews returns empty list when brand has no saved views`() {
        val brandToken = Token.generate<BRAND>()

        val response = service.getViews(brandToken)

        assertThat(response.views).isEmpty()
    }

    @Test
    fun `getViews returns all views for a brand`() {
        val brandToken = Token.generate<BRAND>()
        val otherBrandToken = Token.generate<BRAND>()

        service.createView(brandToken = brandToken, name = "View A", columnKeys = listOf("SKU"))
        service.createView(brandToken = brandToken, name = "View B", columnKeys = listOf("PRICE"))
        service.createView(brandToken = otherBrandToken, name = "Other View", columnKeys = listOf("PRICE"))

        val response = service.getViews(brandToken)

        assertThat(response.views).hasSize(2)
        assertThat(response.views.map { it.name }).containsExactlyInAnyOrder("View A", "View B")
    }

    @Test
    fun `createView returns the newly created view`() {
        val brandToken = Token.generate<BRAND>()

        val response = service.createView(
            brandToken = brandToken,
            name = "My View",
            columnKeys = listOf("SKU", "PRICE"),
        )

        assertThat(response.view!!.token).isNotEmpty()
        assertThat(response.view!!.name).isEqualTo("My View")
        assertThat(response.view!!.columnKeys).containsExactly("SKU", "PRICE")
        assertThat(response.view!!.createdAt).isPositive()
    }

    @Test
    fun `createView allows same name for different brands`() {
        val brandToken = Token.generate<BRAND>()
        val otherBrandToken = Token.generate<BRAND>()
        service.createView(brandToken = brandToken, name = "My View", columnKeys = listOf("SKU"))

        val response = service.createView(brandToken = otherBrandToken, name = "My View", columnKeys = listOf("SKU"))

        assertThat(response.view!!.name).isEqualTo("My View")
    }

    @Test
    fun `updateView updates name and column keys`() {
        val brandToken = Token.generate<BRAND>()
        val created = service.createView(
            brandToken = brandToken,
            name = "Original",
            columnKeys = listOf("SKU"),
        )
        val viewToken = created.view!!.token!!.toToken<BULK_EDITOR_VIEW>()

        val updated = service.updateView(
            brandToken = brandToken,
            token = viewToken,
            updatedName = "Updated",
            updatedColumnKeys = listOf("PRICE", "INVENTORY"),
        )

        assertThat(updated.view!!.name).isEqualTo("Updated")
        assertThat(updated.view!!.columnKeys).containsExactly("PRICE", "INVENTORY")
    }

    @Test
    fun `updateView with same column keys does not change existing values`() {
        val brandToken = Token.generate<BRAND>()
        val created = service.createView(
            brandToken = brandToken,
            name = "Original",
            columnKeys = listOf("SKU"),
        )
        val viewToken = created.view!!.token!!.toToken<BULK_EDITOR_VIEW>()

        val updated = service.updateView(
            brandToken = brandToken,
            token = viewToken,
            updatedName = "Original",
            updatedColumnKeys = listOf("SKU"),
        )

        assertThat(updated.view!!.name).isEqualTo("Original")
        assertThat(updated.view!!.columnKeys).containsExactly("SKU")
    }

    @Test
    fun `deleteView removes the view`() {
        val brandToken = Token.generate<BRAND>()
        val created = service.createView(
            brandToken = brandToken,
            name = "To Delete",
            columnKeys = listOf("SKU"),
        )
        val viewToken = created.view!!.token!!.toToken<BULK_EDITOR_VIEW>()

        service.deleteView(brandToken = brandToken, token = viewToken)

        assertThat(service.getViews(brandToken).views).isEmpty()
    }
}
