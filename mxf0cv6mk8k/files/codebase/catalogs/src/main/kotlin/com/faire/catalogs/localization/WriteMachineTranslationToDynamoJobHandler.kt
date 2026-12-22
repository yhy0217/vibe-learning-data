package com.faire.catalogs.localization

import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.TRANSLATIONS)
internal class WriteMachineTranslationToDynamoJobHandler @Inject constructor(
    private val writer: MachineTranslationDynamoWriter,
) : JobHandler<WriteMachineTranslationToDynamoJob> {

    override fun handle(job: WriteMachineTranslationToDynamoJob): JobRun {
        return try {
            writer.writeToDynamoWithRetry(listOf(job.toRequest()))
            JobRun.done()
        } catch (e: MachineTranslationDynamoWriter.DynamoWriteFailedException) {
            JobRun.tryLater(cause = e)
        }
    }
}
