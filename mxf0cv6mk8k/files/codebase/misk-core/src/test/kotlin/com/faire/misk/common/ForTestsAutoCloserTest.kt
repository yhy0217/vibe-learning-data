package com.faire.misk.common

import com.faire.common.test.ResettableFake
import com.faire.core.executors.FaireExecutors
import com.faire.core.executors.TestFaireExecutors
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea.BACKEND_TEST_INFRA
import com.faire.persistence.TestQueryChecker
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtensionContext

@TagProductArea(BACKEND_TEST_INFRA)
internal class ForTestsAutoCloserTest {
    private val closeOrder = mutableListOf<String>()

    @Test
    fun `executor holders close last when they are injected first`() {
        runAutoCloser(executorHolder(), recording("queryChecker"), reuseInjector = false)

        assertThat(closeOrder).containsExactly("queryChecker", "executors")
    }

    @Test
    fun `executor holders close last when they are injected last`() {
        runAutoCloser(recording("queryChecker"), executorHolder(), reuseInjector = false)

        assertThat(closeOrder).containsExactly("queryChecker", "executors")
    }

    @Test
    fun `every closeable is closed and later failures are suppressed when an early close throws`() {
        val firstFailure = RuntimeException("first failure")
        val secondFailure = RuntimeException("second failure")

        assertThatThrownBy {
            runAutoCloser(
                executorHolder(),
                recording("first", firstFailure),
                recording("second", secondFailure),
                recording("third"),
                reuseInjector = false,
            )
        }.isSameAs(firstFailure)

        assertThat(closeOrder).containsExactly("first", "second", "third", "executors")
        assertThat(firstFailure.suppressed).containsExactly(secondFailure)
    }

    @Test
    fun `a fatal error is rethrown as itself even when an earlier close already failed`() {
        val ordinaryFailure = RuntimeException("ordinary failure")
        val fatalError = OutOfMemoryError("fatal failure")

        assertThatThrownBy {
            runAutoCloser(
                executorHolder(),
                recording("first", ordinaryFailure),
                recording("second", fatalError),
                recording("third"),
                reuseInjector = false,
            )
        }.isSameAs(fatalError)

        assertThat(closeOrder).containsExactly("first", "second")
        assertThat(ordinaryFailure.suppressed).isEmpty()
        assertThat(fatalError.suppressed).isEmpty()
    }

    @Test
    fun `a reused misk injector quiesces executors and runs query checkers without closing anything`() {
        val queryChecker = queryChecker()

        runAutoCloser(executorHolder(), queryChecker, recording("other"), reuseInjector = true)

        assertThat(closeOrder).containsExactly("quiesce", "run", "clearQueries")
    }

    @Test
    fun `a reused misk injector resets resettable closeables instead of closing them`() {
        val fake = resettableCloseable("fake")

        runAutoCloser(fake, queryChecker(), reuseInjector = true)

        assertThat(closeOrder).containsExactly("run", "clearQueries", "fakeReset")
    }

    @Test
    fun `a reused misk injector quiesces test executors`() {
        runAutoCloser(testExecutorHolder(), queryChecker(), reuseInjector = true)

        assertThat(closeOrder).containsExactly("testQuiesce", "run", "clearQueries")
    }

    @Test
    fun `a reused misk injector still runs query checkers and resets fakes when quiesce fails`() {
        val quiesceFailure = RuntimeException("quiesce failure")

        assertThatThrownBy {
            runAutoCloser(
                executorHolder(quiesceFailure),
                queryChecker(),
                resettableCloseable("fake"),
                reuseInjector = true,
            )
        }.isSameAs(quiesceFailure)

        assertThat(closeOrder).containsExactly("quiesce", "run", "clearQueries", "fakeReset")
    }

    @Test
    fun `a misk injector that is not reused closes everything`() {
        runAutoCloser(executorHolder(), recording("other"), reuseInjector = false)

        assertThat(closeOrder).containsExactly("other", "executors")
    }

    private fun runAutoCloser(vararg closeables: AutoCloseable, reuseInjector: Boolean) {
        ForTestsAutoCloser(closeables.toList()).afterEach(miskContext(reuseInjector))
    }

    private fun miskContext(reuseInjector: Boolean): ExtensionContext {
        val store = mockk<ExtensionContext.Store>()
        every { store.get("reuseInjector") } returns reuseInjector
        return mockk {
            every { requiredTestInstances.allInstances } returns listOf(this@ForTestsAutoCloserTest)
            every { getStore(ExtensionContext.Namespace.create(ForTestsAutoCloserTest::class.java)) } returns store
        }
    }

    private fun queryChecker(): TestQueryChecker = mockk(relaxed = true) {
        every { run() } answers { closeOrder += "run" }
        every { clearQueries() } answers { closeOrder += "clearQueries" }
        every { close() } answers { closeOrder += "queryCheckerClosed" }
    }

    private fun executorHolder(quiesceFailure: Throwable? = null): FaireExecutors = mockk {
        every { close() } answers { closeOrder += "executors" }
        every { quiesce(any()) } answers {
            closeOrder += "quiesce"
            quiesceFailure?.let { throw it }
        }
    }

    private fun testExecutorHolder(): TestFaireExecutors = mockk {
        every { close() } answers { closeOrder += "testExecutorsClosed" }
        every { quiesce(any()) } answers { closeOrder += "testQuiesce" }
    }

    private fun resettableCloseable(name: String): AutoCloseable = object : AutoCloseable, ResettableFake {
        override fun close() {
            closeOrder += "${name}Closed"
        }

        override fun reset() {
            closeOrder += "${name}Reset"
        }
    }

    private fun recording(name: String, failure: Throwable? = null): AutoCloseable = AutoCloseable {
        closeOrder += name
        failure?.let { throw it }
    }
}
