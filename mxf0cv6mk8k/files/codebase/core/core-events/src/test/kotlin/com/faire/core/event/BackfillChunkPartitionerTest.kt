package com.faire.core.event

import com.faire.core.logging.LoggingMdc
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.Test

private const val FOO_RUN = "FooBackfill::7"
private const val BAR_RUN = "BarBackfill::9"
private const val PIPELINE_RUN = "af3:orders_dag.load_task::scheduled__2026-12-09T00:00:00+00:00"

@TagProductArea(ProductArea.EVENTS)
internal class BackfillChunkPartitionerTest {
    private var nextId = 0
    private val liveA = wrapper("A", rop = "live-rop", ropt = "http.handler")
    private val fooB = wrapper("B", rop = FOO_RUN, ropt = LoggingMdc.OPT_BACKFILL)
    private val liveC = wrapper("C", rop = "live-rop", ropt = "http.handler")
    private val fooD = wrapper("D", rop = FOO_RUN, ropt = LoggingMdc.OPT_BACKFILL)
    private val barE = wrapper("E", rop = BAR_RUN, ropt = LoggingMdc.OPT_BACKFILL)
    private val liveB = wrapper("B", rop = null, ropt = null)
    private val chunk = listOf(liveA, fooB, liveC, fooD, barE, liveB)

    @Test
    fun `grouped puts each backfill run in its own call and keeps a key shared with live traffic in the live call`() {
        assertThat(BackfillChunkPartitioner.grouped(chunk)).containsExactly(
            listOf(liveA, fooB, liveC, liveB),
            listOf(fooD),
            listOf(barE),
        )
    }

    @Test
    fun `grouped keeps a key shared by two backfill runs in the live call`() {
        val barB = wrapper("B", rop = BAR_RUN, ropt = LoggingMdc.OPT_BACKFILL)

        assertThat(BackfillChunkPartitioner.grouped(listOf(fooB, fooD, barB))).containsExactly(
            listOf(fooB, barB),
            listOf(fooD),
        )
    }

    @Test
    fun `grouped puts an analytics pipeline run in its own call`() {
        val pipelineD = wrapper("D", rop = PIPELINE_RUN, ropt = LoggingMdc.OPT_ANALYTICS_PIPELINE)
        val pipelineF = wrapper("F", rop = PIPELINE_RUN, ropt = LoggingMdc.OPT_ANALYTICS_PIPELINE)

        assertThat(BackfillChunkPartitioner.grouped(listOf(liveA, pipelineD, fooB, pipelineF, barE))).containsExactly(
            listOf(liveA),
            listOf(pipelineD, pipelineF),
            listOf(fooB),
            listOf(barE),
        )
    }

    @Test
    fun `only root operation types accepted by root workload attribution mark a run`() {
        val taskNamedBackfill = wrapper("X", rop = "BackfillCategoryTileImagesTask::1", ropt = "task")
        val backfillRopWithoutType = wrapper("Y", rop = FOO_RUN, ropt = null)
        val pipelineRopWithLowercaseType = wrapper("Z", rop = PIPELINE_RUN, ropt = "analyticspipeline")
        val wrappers = listOf(liveA, taskNamedBackfill, backfillRopWithoutType, pipelineRopWithLowercaseType, liveC)

        assertThat(BackfillChunkPartitioner.grouped(wrappers)).containsExactly(wrappers)
    }

    @Test
    fun `empty chunk has no calls`() {
        assertThat(BackfillChunkPartitioner.grouped(listOf())).isEmpty()
    }

    private data class KeyedEvent(val key: String, val id: Int) : Event {
        override fun shardingKey(): String = key
    }

    private fun wrapper(key: String, rop: String?, ropt: String?): EventWrapper<Event> = EventWrapper(
        event = KeyedEvent(key, nextId++),
        published_at = DateTime(0),
        dispatched_at = DateTime(0),
        root_operation_id = rop,
        root_operation_type = ropt,
        publisher = "backend",
        publisher_region = null,
    )
}
