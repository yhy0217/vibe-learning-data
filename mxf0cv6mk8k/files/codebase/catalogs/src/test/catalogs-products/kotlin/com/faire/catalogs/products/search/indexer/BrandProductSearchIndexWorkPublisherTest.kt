package com.faire.catalogs.products.search.indexer

import com.faire.catalogs.post_transaction_work.FakePostTransactionWorkPublisher
import com.faire.catalogs.post_transaction_work.PostTransactionWorkOrigin
import com.faire.catalogs.products.search.indexer.IndexUpdateRequest.UpdateScope
import com.faire.catalogs.products.search.indexer.service.BrandProductSearchIndexWorkOrigin.PRODUCT_CREATE
import com.faire.catalogs.products.search.indexer.service.BrandProductSearchIndexWorkOrigin.PRODUCT_UPDATE
import com.faire.catalogs.products.search.indexer.service.BrandProductSearchIndexWorkOrigin.SYNC_FALLBACK
import com.faire.catalogs.products.search.indexer.service.BrandProductSearchIndexWorkPublisher
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.WriteSession
import com.faire.proto.products.search_index.BrandProductSearchIndexRefresh
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val LATER_DELAY_MILLIS = 1_000L

@TagProductArea(ProductArea.BRAND_PORTAL_SEARCH)
internal class BrandProductSearchIndexWorkPublisherTest {
    private val workPublisher = FakePostTransactionWorkPublisher<BrandProductSearchIndexRefresh>(
        queueName = "brand-product-search-index",
    )
    private val clock = TestClock()
    private val publisher = BrandProductSearchIndexWorkPublisher(workPublisher, clock)

    @Test
    fun `queuing a product many times in one transaction records one refresh at commit`() {
        val productToken = Token.generate<PRODUCT>()
        val transaction = FakeTransaction()
        val firstQueuedMillis = clock.currentTimeMillis()

        publisher.publishFullRefreshBeforeCommit(transaction.session, productToken, PRODUCT_UPDATE)
        clock.advance(LATER_DELAY_MILLIS)
        publisher.publishFullRefreshBeforeCommit(transaction.session, productToken, PRODUCT_UPDATE)

        assertThat(workPublisher.published).isEmpty()

        transaction.commit()

        assertThat(recordedRefreshes()).containsExactly(fullRefresh(productToken, firstQueuedMillis))
        assertThat(recordedOrigins()).containsExactly(PRODUCT_UPDATE)
    }

    @Test
    fun `a product create queued in the transaction tags the refresh as a create even after its option updates`() {
        val productToken = Token.generate<PRODUCT>()
        val transaction = FakeTransaction()
        val firstQueuedMillis = clock.currentTimeMillis()

        publisher.publishFullRefreshBeforeCommit(transaction.session, productToken, PRODUCT_UPDATE)
        clock.advance(LATER_DELAY_MILLIS)
        publisher.publishFullRefreshBeforeCommit(transaction.session, productToken, PRODUCT_CREATE)
        publisher.publishFullRefreshBeforeCommit(transaction.session, productToken, PRODUCT_UPDATE)
        transaction.commit()

        assertThat(recordedRefreshes()).containsExactly(fullRefresh(productToken, firstQueuedMillis))
        assertThat(recordedOrigins()).containsExactly(PRODUCT_CREATE)
    }

    @Test
    fun `each product queued in a transaction gets its own refresh and origin`() {
        val firstToken = Token.generate<PRODUCT>()
        val secondToken = Token.generate<PRODUCT>()
        val transaction = FakeTransaction()

        publisher.publishFullRefreshBeforeCommit(transaction.session, firstToken, PRODUCT_CREATE)
        publisher.publishFullRefreshBeforeCommit(transaction.session, secondToken, PRODUCT_UPDATE)
        transaction.commit()

        assertThat(recordedRefreshes()).containsExactly(
            fullRefresh(firstToken, clock.currentTimeMillis()),
            fullRefresh(secondToken, clock.currentTimeMillis()),
        )
        assertThat(recordedOrigins()).containsExactly(PRODUCT_CREATE, PRODUCT_UPDATE)
    }

    @Test
    fun `a product queued after the batch was recorded gets its own refresh in the same transaction`() {
        val firstToken = Token.generate<PRODUCT>()
        val lateToken = Token.generate<PRODUCT>()
        val transaction = FakeTransaction()

        publisher.publishFullRefreshBeforeCommit(transaction.session, firstToken, PRODUCT_UPDATE)
        transaction.beforeCommit {
            publisher.publishFullRefreshBeforeCommit(transaction.session, lateToken, PRODUCT_UPDATE)
        }
        transaction.commit()

        assertThat(recordedRefreshes()).containsExactly(
            fullRefresh(firstToken, clock.currentTimeMillis()),
            fullRefresh(lateToken, clock.currentTimeMillis()),
        )
    }

    @Test
    fun `a rolled-back transaction records nothing and the next transaction starts fresh`() {
        val productToken = Token.generate<PRODUCT>()
        val rolledBack = FakeTransaction()
        publisher.publishFullRefreshBeforeCommit(rolledBack.session, productToken, PRODUCT_CREATE)
        rolledBack.rollBack()

        clock.advance(LATER_DELAY_MILLIS)
        val next = FakeTransaction()
        publisher.publishFullRefreshBeforeCommit(next.session, productToken, PRODUCT_UPDATE)
        next.commit()

        assertThat(recordedRefreshes()).containsExactly(fullRefresh(productToken, clock.currentTimeMillis()))
        assertThat(recordedOrigins()).containsExactly(PRODUCT_UPDATE)
    }

    @Test
    fun `an immediate refresh is recorded with its origin`() {
        val productToken = Token.generate<PRODUCT>()

        publisher.publishFullRefresh(FakeTransaction().session, productToken, SYNC_FALLBACK)

        assertThat(recordedRefreshes()).containsExactly(fullRefresh(productToken, clock.currentTimeMillis()))
        assertThat(recordedOrigins()).containsExactly(SYNC_FALLBACK)
    }

    private fun recordedRefreshes(): List<BrandProductSearchIndexRefresh> =
        workPublisher.published.map { BrandProductSearchIndexRefresh.ADAPTER.decode(it.payload.toByteArray()) }

    private fun recordedOrigins(): List<PostTransactionWorkOrigin> = workPublisher.published.map { it.origin }

    private fun fullRefresh(productToken: Token<PRODUCT>, eventTimestampMillis: Long): BrandProductSearchIndexRefresh =
        IndexUpdateRequest.of(productToken, eventTimestampMillis, UpdateScope.FULL).toBrandProductSearchIndexRefresh()

    /** Stands in for a write transaction: runs before-commit tasks in order, including ones added while committing. */
    private class FakeTransaction {
        private val beforeCommitTasks = ArrayDeque<Runnable>()
        private val rollbackTasks = mutableListOf<Runnable>()

        val session = mockk<WriteSession> {
            every { addBeforeTransactionCompleteTask(any()) } answers { beforeCommitTasks.addLast(firstArg()) }
            every { addPostRollbackTask(any()) } answers { rollbackTasks.add(firstArg()) }
        }

        fun beforeCommit(task: () -> Unit) {
            beforeCommitTasks.addLast(Runnable { task() })
        }

        fun commit() {
            while (beforeCommitTasks.isNotEmpty()) {
                beforeCommitTasks.removeFirst().run()
            }
        }

        fun rollBack() {
            for (task in rollbackTasks) {
                task.run()
            }
        }
    }
}
