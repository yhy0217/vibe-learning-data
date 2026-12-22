package com.faire.shipments.jobs.ups

import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.vendor.ups.UpsLeadTnSftpOutputService
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.SHIPPING)
internal class QueueUpsCustomSolutionInputShipmentsJobHandlerTest {

    private val service: UpsLeadTnSftpOutputService = mockk(relaxed = true)
    private val handler = QueueUpsCustomSolutionInputShipmentsJobHandler(service)

    @Test
    fun `delegates the job to the service and returns done`() {
        val handledJobs = mutableListOf<QueueUpsCustomSolutionInputShipmentsJob>()
        every { service.queueCustomSolutionInputShipments(any()) } answers { handledJobs.add(firstArg()) }
        val job = QueueUpsCustomSolutionInputShipmentsJob(nowMillis = 0L, entries = listOf())

        val result = handler.handle(job)

        assertThat(result).isEqualTo(JobRun.done())
        assertThat(handledJobs).containsExactly(job)
    }
}
