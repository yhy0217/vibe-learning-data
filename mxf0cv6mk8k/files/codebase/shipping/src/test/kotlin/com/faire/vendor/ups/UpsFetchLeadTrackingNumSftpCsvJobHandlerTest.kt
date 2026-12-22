package com.faire.vendor.ups

import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.shipments.jobs.ups.UpsFetchLeadTrackingNumSftpCsvJob
import com.faire.shipments.jobs.ups.UpsFetchLeadTrackingNumSftpCsvJobHandler
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.SHIPPING)
internal class UpsFetchLeadTrackingNumSftpCsvJobHandlerTest {

    private val service: UpsLeadTnSftpOutputService = mockk(relaxed = true)
    private val clock: Clock = mockk()
    private val now = DateTime(2024, 1, 15, 10, 0)

    private val handler = UpsFetchLeadTrackingNumSftpCsvJobHandler(service, clock)

    private val listPendingFilesCalls = mutableListOf<Unit>()
    private val processFileCalls = mutableListOf<ProcessFileCall>()
    private val setLastProcessedFileCalls = mutableListOf<String>()

    @BeforeEach
    fun setUp() {
        listPendingFilesCalls.clear()
        processFileCalls.clear()
        setLastProcessedFileCalls.clear()
        every { clock.currentDateTime() } returns now
        every { service.listPendingFiles() } answers {
            listPendingFilesCalls.add(Unit)
            listOf()
        }
        every { service.processFile(any(), any()) } answers {
            processFileCalls.add(
                ProcessFileCall(
                    fileName = firstArg(),
                    now = secondArg(),
                ),
            )
            true
        }
        every { service.setLastProcessedFile(any()) } answers {
            setLastProcessedFileCalls.add(firstArg())
        }
    }

    @Test
    fun `processes all files and checkpoints the last successful file`() {
        every { service.listPendingFiles() } answers {
            listPendingFilesCalls.add(Unit)
            listOf("file1.csv", "file2.csv")
        }

        val result = handler.handle(UpsFetchLeadTrackingNumSftpCsvJob())

        assertThat(result).isEqualTo(JobRun.done())
        assertThat(setLastProcessedFileCalls).containsExactly("file2.csv")
    }

    @Test
    fun `stops at first failure, checkpoints previous file, returns retry`() {
        every { service.listPendingFiles() } answers {
            listPendingFilesCalls.add(Unit)
            listOf("file1.csv", "file2.csv", "file3.csv")
        }
        every { service.processFile("file1.csv", any()) } answers {
            processFileCalls.add(ProcessFileCall("file1.csv", secondArg()))
            true
        }
        every { service.processFile("file2.csv", any()) } answers {
            processFileCalls.add(ProcessFileCall("file2.csv", secondArg()))
            false
        }

        val result = handler.handle(UpsFetchLeadTrackingNumSftpCsvJob())

        assertThat(result).isEqualTo(JobRun.retry())
        assertThat(processFileCalls.map { it.fileName }).doesNotContain("file3.csv")
        assertThat(setLastProcessedFileCalls).containsExactly("file1.csv")
    }

    @Test
    fun `does not checkpoint when the first file fails`() {
        every { service.listPendingFiles() } answers {
            listPendingFilesCalls.add(Unit)
            listOf("file1.csv", "file2.csv")
        }
        every { service.processFile("file1.csv", any()) } answers {
            processFileCalls.add(ProcessFileCall("file1.csv", secondArg()))
            false
        }

        val result = handler.handle(UpsFetchLeadTrackingNumSftpCsvJob())

        assertThat(result).isEqualTo(JobRun.retry())
        assertThat(setLastProcessedFileCalls).isEmpty()
    }

    private data class ProcessFileCall(
        val fileName: String,
        val now: DateTime,
    )
}
