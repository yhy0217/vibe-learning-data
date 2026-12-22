package com.faire.catalogs.prepack

import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.catalogs.persistence.entities.DbCatalogProductOption
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.test.ResettableFake
import com.faire.core.time.Clock
import com.faire.persistence.DbEntity
import com.faire.persistence.TransactionRetryStrategy
import com.faire.persistence.Transactor
import com.faire.persistence.UpdateEntityListener
import com.faire.persistence.WriteSession
import com.faire.persistence.utils.isRowLockNotAvailable
import com.faire.persistence.utils.isThrowableCauseDbContention
import com.google.inject.Provider
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.util.Collections
import java.util.WeakHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

private const val BUMP_THREAD_NAME = "out-of-band-product-bump"
private const val BUMP_TIMEOUT_MILLIS = 30_000L

/**
 * Attempts the product write of `BumpParentEntityVersionJobHandler` from another thread
 * the first time each transaction attempt updates one of the product's options.
 * Like the job, it takes the product row lock with NOWAIT and backs off when another transaction holds it.
 * The option update waits for the bump's commit or failure, so the lock attempt overlaps the batch transaction.
 */
@Singleton
class FakeConcurrentProductBumpListener @Inject internal constructor(
    private val transactorProvider: Provider<Transactor>,
    private val clock: Clock,
) : UpdateEntityListener, ResettableFake {
    @Volatile
    private var targetProductToken: Token<PRODUCT>? = null

    @Volatile
    private var targetThread: Thread? = null

    val bumpAttempts = AtomicInteger()

    val bumpCommits = AtomicInteger()

    val bumpBackOffs = AtomicInteger()

    val bumpFailures: MutableList<Exception> = Collections.synchronizedList(mutableListOf())

    private val bumpThreads: MutableList<Thread> = Collections.synchronizedList(mutableListOf())

    private val sessionsWithBump: MutableSet<WriteSession> = Collections.synchronizedSet(
        Collections.newSetFromMap(WeakHashMap()),
    )

    fun targetProductOnCurrentThread(productToken: Token<PRODUCT>) {
        targetProductToken = productToken
        targetThread = Thread.currentThread()
    }

    override fun beforeUpdate(session: WriteSession, entity: DbEntity) {
        val productToken = targetProductToken ?: return
        if (Thread.currentThread() != targetThread) return
        if (entity !is DbCatalogProductOption || entity.productToken != productToken) return
        if (!sessionsWithBump.add(session)) return

        bumpAttempts.incrementAndGet()
        val bumpOutcome = CountDownLatch(1)
        val bumpThread = thread(name = BUMP_THREAD_NAME) { bumpProduct(productToken, bumpOutcome) }
        bumpThreads.add(bumpThread)
        check(bumpOutcome.await(BUMP_TIMEOUT_MILLIS, TimeUnit.MILLISECONDS)) {
            "Concurrent product bump did not commit or fail while the batch transaction was open"
        }
    }

    fun awaitBumps() {
        val threads = synchronized(bumpThreads) { bumpThreads.toList() }
        for (bumpThread in threads) {
            bumpThread.join(BUMP_TIMEOUT_MILLIS)
            check(!bumpThread.isAlive) { "Concurrent product bump did not finish" }
        }
    }

    override fun reset() {
        awaitBumps()
        targetProductToken = null
        targetThread = null
        bumpAttempts.set(0)
        bumpCommits.set(0)
        bumpBackOffs.set(0)
        bumpFailures.clear()
        bumpThreads.clear()
        sessionsWithBump.clear()
    }

    private fun bumpProduct(productToken: Token<PRODUCT>, bumpOutcome: CountDownLatch) {
        try {
            transactorProvider.get().callPrimary(retryStrategy = TransactionRetryStrategy.NO_RETRIES) { session ->
                session.addPostCommitTask { bumpOutcome.countDown() }
                val dbProduct = requireNotNull(
                    session.getByTokenForUpdateNoWait(DbCatalogProduct::class.java, productToken),
                )
                dbProduct.updatedAt = clock.currentDateTime()
                session.update(dbProduct)
            }
            bumpCommits.incrementAndGet()
        } catch (e: Exception) {
            if (e.isRowLockNotAvailable() || isThrowableCauseDbContention(e)) {
                bumpBackOffs.incrementAndGet()
            } else {
                bumpFailures.add(e)
            }
        } finally {
            bumpOutcome.countDown()
        }
    }
}
