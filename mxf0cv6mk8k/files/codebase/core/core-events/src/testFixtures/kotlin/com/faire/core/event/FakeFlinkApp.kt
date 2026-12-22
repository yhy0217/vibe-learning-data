package com.faire.core.event

/**
 * Test double for an external Flink streaming job, for use in integration/component tests.
 *
 * A real Flink job consumes one or more source event streams, transforms them, and publishes to one
 * or more sink streams. This base reproduces that source -> pipeline -> sink shape on top of
 * [TestEventBus]: a test publishes the source events the system would emit, "runs" the fake job, and
 * then asserts on the sink events (and any downstream consumers they trigger).
 *
 * Subclass it to model a specific job — declare the source streams in [sources] and the transform in
 * [pipeline] — then call [runJob] from the test to fire the job once.
 */
abstract class FakeFlinkApp(
    private val testEventBus: TestEventBus,
) {
    /** The source event streams this job consumes, identified by event class. */
    protected abstract fun sources(): List<Class<out Event>>

    /** Transforms the collected source events into the sink events to publish. */
    abstract fun pipeline(sourceEvents: List<Event>): List<Event>

    /**
     * Call this from an integration test to trigger the fake Flink job.
     *
     * Runs the [pipeline] over the events currently published on each declared source stream and
     * publishes each resulting sink event as if produced by the external job. Reads the source
     * events non-destructively via [TestEventBus.listPublishedEvents], so they remain queryable
     * afterwards; calling [runJob] again would re-process the same source events.
     */
    fun runJob() {
        val sourceEvents = sources().flatMap { testEventBus.listPublishedEvents(it) }
        pipeline(sourceEvents).forEach { testEventBus.simulatePublish(it) }
    }
}
