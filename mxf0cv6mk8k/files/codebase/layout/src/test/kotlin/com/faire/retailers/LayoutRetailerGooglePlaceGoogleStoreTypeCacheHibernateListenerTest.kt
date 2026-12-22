package com.faire.retailers

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea.RETAILER_STYLE_QUIZ
import com.faire.layout.persistence.DbRetailerGooglePlace
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.hibernate.event.spi.PostUpdateEvent
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(RETAILER_STYLE_QUIZ)
internal class LayoutRetailerGooglePlaceGoogleStoreTypeCacheHibernateListenerTest {
    private val cache = mockk<RetailerGoogleStoreTypeCache>()
    private val transactor = mockk<Transactor>()
    private val session = mockk<WriteSession>()
    private val postCommitTasks = mutableListOf<Runnable>()
    private val invalidatedBatches = mutableListOf<List<Token<RETAILER>>>()

    private val listener = LayoutRetailerGooglePlaceGoogleStoreTypeCacheHibernateListener(
        transactorProvider = { transactor },
        retailerGoogleStoreTypeCacheProvider = { cache },
    )

    @BeforeEach
    fun setUp() {
        every { transactor.joinReadOnly() } returns session
        every { session.addPostCommitTask(any(), any()) } answers {
            postCommitTasks += secondArg<Runnable>()
        }
        every { cache.invalidateAll(any()) } answers {
            invalidatedBatches += firstArg<Collection<Token<RETAILER>>>().toList()
        }
    }

    @Test
    fun `invalidates cache on insert`() {
        val retailerToken = Token.generate<RETAILER>()

        listener.onPostInsert(
            mockk { every { entity } returns googlePlaceMock(retailerToken) },
        )
        runPostCommitTasks()

        assertThat(invalidatedBatches).containsExactly(listOf(retailerToken))
    }

    @Test
    fun `invalidates cache on update when a tracked column changes`() {
        val retailerToken = Token.generate<RETAILER>()

        listener.onPostUpdate(
            postUpdateEvent(
                retailerToken = retailerToken,
                oldPrimaryGoogleStoreType = "Clothing store",
                newPrimaryGoogleStoreType = "International airport",
            ),
        )
        runPostCommitTasks()

        assertThat(invalidatedBatches).containsExactly(listOf(retailerToken))
    }

    @Test
    fun `does not invalidate cache on update when no tracked column changes`() {
        val retailerToken = Token.generate<RETAILER>()

        listener.onPostUpdate(
            postUpdateEvent(
                retailerToken = retailerToken,
                oldPrimaryGoogleStoreType = "Clothing store",
                newPrimaryGoogleStoreType = "Clothing store",
            ),
        )
        runPostCommitTasks()

        assertThat(invalidatedBatches).isEmpty()
    }

    private fun runPostCommitTasks() {
        postCommitTasks.toList().forEach { it.run() }
        postCommitTasks.clear()
    }

    private fun postUpdateEvent(
        retailerToken: Token<RETAILER>,
        oldPrimaryGoogleStoreType: String,
        newPrimaryGoogleStoreType: String,
    ): PostUpdateEvent {
        return mockk {
            every { entity } returns googlePlaceMock(retailerToken)
            every { persister.propertyNames } returns arrayOf("primaryGoogleStoreType", "googleStoreTypes")
            every { oldState } returns arrayOf(oldPrimaryGoogleStoreType, listOf("Clothing store"))
            every { state } returns arrayOf(newPrimaryGoogleStoreType, listOf("Clothing store"))
        }
    }

    private fun googlePlaceMock(retailerToken: Token<RETAILER>): Any {
        val compositeId = mockk<DbRetailerGooglePlace.RetailerGooglePlaceId> {
            every { this@mockk.retailerToken } returns retailerToken
        }
        return mockk<DbRetailerGooglePlace> {
            every { cid } returns compositeId
        }
    }
}
