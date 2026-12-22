package com.faire.catalogs.bulk_products

import com.faire.events.EventRecorder
import com.faire.proto.data.RecordClientEventRequest
import io.mockk.every
import io.mockk.mockk
import java.util.concurrent.CopyOnWriteArrayList

class BulkProductUploadPeteRecorderFixture {
    private val requests = CopyOnWriteArrayList<RecordClientEventRequest>()

    val recorder = BulkProductUploadPeteRecorder(
        mockk<EventRecorder> {
            every { recordPeteEvent(any(), capture(requests), clientInitiated = false) } returns true
        },
    )

    fun runCreatedParameters(): List<List<String>> {
        return requests.filter { it.eventKey == "bulk_product_upload-import_run_created-success" }
            .map { it.parameterTokens }
    }
}
