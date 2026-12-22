package com.faire.catalogs.bulk_products.images

import com.faire.core.executors.FaireExecutors
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.Instant
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

private const val PHOTO_COUNT = 40
private val PAST_ALL_COPIES: Duration = Duration.ofHours(1)
private val LATCH_TIMEOUT: Duration = Duration.ofSeconds(10)

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class PhotoUploadsCopierTest {
    private val executor: ExecutorService = Executors.newVirtualThreadPerTaskExecutor()
    private val clock = TestClock()
    private val copier = PhotoUploadsCopier(
        faireExecutors = mockk<FaireExecutors> {
            every { newVirtualThreadPerTaskExecutor(any(), any()) } returns executor
        },
        clock = clock,
    )
    private val photos = (1..PHOTO_COUNT).map { "photo-$it.jpg" }

    @AfterEach
    fun tearDown() {
        executor.shutdownNow()
    }

    @Test
    fun `copyAll should copy every photo before the deadline`() {
        val copiedPhotos = Collections.synchronizedSet(mutableSetOf<String>())

        val counts = copier.copyAll(photos, deadlineAfter(PAST_ALL_COPIES)) { copiedPhotos += it }

        assertThat(counts).isEqualTo(PhotoCopyCounts(copied = PHOTO_COUNT, failed = 0, skippedForTime = 0))
        assertThat(copiedPhotos).containsExactlyInAnyOrderElementsOf(photos)
    }

    @Test
    fun `copyAll should count a failed copy and still copy the other photos`() {
        val copiedPhotos = Collections.synchronizedSet(mutableSetOf<String>())

        val copyFailure = IllegalStateException("copy failed")

        val counts = copier.copyAll(photos, deadlineAfter(PAST_ALL_COPIES)) { photo ->
            if (photo == photos.first()) throw copyFailure
            copiedPhotos += photo
        }

        assertThat(counts).isEqualTo(
            PhotoCopyCounts(copied = PHOTO_COUNT - 1, failed = 1, skippedForTime = 0, firstFailure = copyFailure),
        )
        assertThat(copiedPhotos).containsExactlyInAnyOrderElementsOf(photos.drop(1))
    }

    @Test
    fun `copyAll should run up to the parallel copy limit at once and never more`() {
        val running = AtomicInteger()
        val mostRunning = AtomicInteger()
        val firstCopiesStarted = CountDownLatch(PhotoUploads.MAX_PARALLEL_COPIES)

        copier.copyAll(photos, deadlineAfter(PAST_ALL_COPIES)) {
            mostRunning.accumulateAndGet(running.incrementAndGet(), ::maxOf)
            firstCopiesStarted.countDown()
            awaitLatch(firstCopiesStarted)
            running.decrementAndGet()
        }

        assertThat(mostRunning.get()).isEqualTo(PhotoUploads.MAX_PARALLEL_COPIES)
    }

    @Test
    fun `copyAll should start no copy once the deadline has passed`() {
        val copyCalls = AtomicInteger()

        val counts = copier.copyAll(photos, clock.currentInstant()) { copyCalls.incrementAndGet() }

        assertThat(counts).isEqualTo(PhotoCopyCounts(copied = 0, failed = 0, skippedForTime = PHOTO_COUNT))
        assertThat(copyCalls.get()).isEqualTo(0)
    }

    @Test
    fun `copyAll should finish started copies and skip the rest when the deadline passes during the copy`() {
        val deadline = deadlineAfter(Duration.ofMinutes(1))
        val firstCopiesStarted = CountDownLatch(PhotoUploads.MAX_PARALLEL_COPIES)
        val deadlinePassed = CountDownLatch(1)

        val counts = copier.copyAll(photos, deadline) { photo ->
            firstCopiesStarted.countDown()
            if (photo == photos.first()) {
                awaitLatch(firstCopiesStarted)
                clock.advance(Duration.ofMinutes(2))
                deadlinePassed.countDown()
            } else {
                awaitLatch(deadlinePassed)
            }
        }

        assertThat(counts).isEqualTo(
            PhotoCopyCounts(
                copied = PhotoUploads.MAX_PARALLEL_COPIES,
                failed = 0,
                skippedForTime = PHOTO_COUNT - PhotoUploads.MAX_PARALLEL_COPIES,
            ),
        )
    }

    @Test
    fun `copyAll should rethrow an interrupted copy instead of counting it as failed`() {
        assertThatThrownBy {
            copier.copyAll(photos, deadlineAfter(PAST_ALL_COPIES)) { photo ->
                if (photo == photos.first()) throw InterruptedException("interrupted")
            }
        }.isInstanceOf(InterruptedException::class.java)
    }

    @Test
    fun `copyAll should end the copy and interrupt running copies when the calling thread is interrupted`() {
        val copyStarted = CountDownLatch(1)
        val neverReleased = CountDownLatch(1)
        val copyInterrupted = CountDownLatch(1)
        val thrown = AtomicReference<Throwable>()
        val caller = Thread.ofPlatform().start {
            try {
                copier.copyAll(photos, deadlineAfter(PAST_ALL_COPIES)) {
                    copyStarted.countDown()
                    try {
                        neverReleased.await(LATCH_TIMEOUT.toMillis(), TimeUnit.MILLISECONDS)
                    } catch (e: InterruptedException) {
                        copyInterrupted.countDown()
                        throw e
                    }
                }
            } catch (e: InterruptedException) {
                thrown.set(e)
            }
        }

        awaitLatch(copyStarted)
        caller.interrupt()
        caller.join(LATCH_TIMEOUT.toMillis())

        assertThat(thrown.get()).isInstanceOf(InterruptedException::class.java)
        assertThat(copyInterrupted.await(LATCH_TIMEOUT.toMillis(), TimeUnit.MILLISECONDS)).isTrue()
    }

    private fun deadlineAfter(duration: Duration): Instant = clock.currentInstant().plus(duration)

    private fun awaitLatch(latch: CountDownLatch) {
        check(latch.await(LATCH_TIMEOUT.toMillis(), TimeUnit.MILLISECONDS)) { "Timed out waiting for the copy" }
    }
}
