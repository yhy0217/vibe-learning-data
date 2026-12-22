package com.faire.catalogs.products.search.listeners

import com.faire.api.isIllegalStateException
import com.faire.catalogs.persistence.entities.DbCatalogProductCustomization
import com.faire.catalogs.persistence.entities.DbCatalogProductPublishReadiness
import com.faire.catalogs.products.search.indexer.IndexUpdateRequest.UpdateScope
import com.faire.catalogs.products.search.indexer.service.BrandProductSearchIndexRefreshScheduler
import com.faire.catalogs.products.search.indexer.service.BrandProductSearchIndexWorkOrigin
import com.faire.catalogs.products.search.indexer.service.BrandProductSearchIndexWorkOrigin.PRODUCT_UPDATE
import com.faire.catalogs.products.search.listeners.service.CatalogBrandProductSearchIndexEventListener
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.google.inject.Provider
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.hibernate.event.spi.PostDeleteEvent
import org.hibernate.event.spi.PostInsertEvent
import org.junit.jupiter.api.Named
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.MethodSource

@TagProductArea(ProductArea.BRAND_PORTAL_SEARCH)
internal class CatalogBrandProductSearchIndexEventListenerTest {
    private val scheduledCalls = mutableListOf<ScheduledCall>()
    private val scheduler = mockk<BrandProductSearchIndexRefreshScheduler> {
        every { schedule(any(), any(), any(), any()) } answers {
            scheduledCalls += ScheduledCall(firstArg(), secondArg(), thirdArg(), arg(3))
        }
    }

    private val session = mockk<WriteSession>()
    private var writeSession: WriteSession? = session
    private val transactor = mockk<Transactor> {
        every { joinReadWrite() } answers { writeSession }
    }

    private val listener = CatalogBrandProductSearchIndexEventListener(scheduler, Provider { transactor })

    @Test
    fun `onPostInsert schedules CORE_DATA for a new product customization`() {
        val productToken = Token.generate<PRODUCT>()
        val event = mockk<PostInsertEvent> {
            every { entity } returns mockk<DbCatalogProductCustomization> {
                every { this@mockk.productToken } returns productToken
            }
        }

        listener.onPostInsert(event)

        assertThat(scheduledCalls).containsExactly(
            ScheduledCall(session, productToken, setOf(UpdateScope.CORE_DATA), PRODUCT_UPDATE),
        )
    }

    @ParameterizedTest
    @MethodSource("publishReadinessRowWrites")
    fun `adding or removing a draft's publish readiness row schedules PUBLISH_READINESS`(
        fire: (CatalogBrandProductSearchIndexEventListener, Any) -> Unit,
    ) {
        val productToken = Token.generate<PRODUCT>()

        fire(listener, mockk<DbCatalogProductPublishReadiness> { every { token } returns productToken })

        assertThat(scheduledCalls).containsExactly(
            ScheduledCall(session, productToken, setOf(UpdateScope.PUBLISH_READINESS), PRODUCT_UPDATE),
        )
    }

    @Test
    fun `onPostInsert ignores an entity with no dispatch branch`() {
        val event = mockk<PostInsertEvent> { every { entity } returns "not a tracked entity" }

        listener.onPostInsert(event)

        assertThat(scheduledCalls).isEmpty()
    }

    @Test
    fun `onPostInsert fails the write when it fires outside a read-write transaction`() {
        writeSession = null
        val event = mockk<PostInsertEvent> {
            every { entity } returns mockk<DbCatalogProductCustomization> {
                every { productToken } returns Token.generate()
            }
        }

        assertThatThrownBy { listener.onPostInsert(event) }
            .isIllegalStateException("Brand product search index listener fired outside a read-write transaction")

        assertThat(scheduledCalls).isEmpty()
    }

    @Test
    fun `onPostInsert ignores an untracked entity outside a read-write transaction`() {
        writeSession = null
        val event = mockk<PostInsertEvent> { every { entity } returns "not a tracked entity" }

        listener.onPostInsert(event)

        assertThat(scheduledCalls).isEmpty()
    }

    companion object {
        @JvmStatic
        fun publishReadinessRowWrites(): List<Named<(CatalogBrandProductSearchIndexEventListener, Any) -> Unit>> =
            listOf(
                Named.of("row added", insert),
                Named.of("row removed", delete),
            )
    }
}

private val insert: (CatalogBrandProductSearchIndexEventListener, Any) -> Unit = { listener, dbEntity ->
    listener.onPostInsert(mockk<PostInsertEvent> { every { entity } returns dbEntity })
}
private val delete: (CatalogBrandProductSearchIndexEventListener, Any) -> Unit = { listener, dbEntity ->
    listener.onPostDelete(mockk<PostDeleteEvent> { every { entity } returns dbEntity })
}

private data class ScheduledCall(
    val session: WriteSession,
    val productToken: Token<PRODUCT>,
    val changedScopes: Set<UpdateScope>,
    val origin: BrandProductSearchIndexWorkOrigin,
)
