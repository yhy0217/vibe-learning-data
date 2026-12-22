package com.faire.shipping.actions

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.misk.web.WebActionHandlerTester
import com.faire.shipping.TestShippingAppModule
import com.faire.shipping.documents.actions.GetShippingDocumentsAction
import com.faire.shipping.documents.actions.UploadShippingDocumentsAction
import com.faire.shipping.shipments.actions.SetSendRemindersAction
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import javax.ws.rs.core.MediaType
import kotlin.reflect.jvm.javaMethod

@MiskTest(startService = true)
@TagProductArea(ProductArea.SHIPPING)
internal class ShippingWebActionsTest {
    @MiskTestModule
    private val module = object : KAbstractModule() {
        override fun configure() {
            install(TestShippingAppModule())
            install(WebActionHandlerTester.Module)
        }
    }

    @Inject
    private lateinit var webActionHandlerTester: WebActionHandlerTester

    @Test
    fun `API methods should go to the correct handlers`() {
        assertThat(
            webActionHandlerTester.handlerFor(
                method = "POST",
                path = "/api/v2/shipment/documents/upload-batch",
                mediaType = MediaType.MULTIPART_FORM_DATA,
            ),
        ).isEqualTo(UploadShippingDocumentsAction::uploadShippingDocuments.javaMethod)
    }

    @Test
    fun `API methods should go to the get shipment documents handler`() {
        assertThat(
            webActionHandlerTester.handlerFor(
                method = "GET",
                path = "/api/v2/shipment/documents",
                mediaType = MediaType.APPLICATION_JSON,
            ),
        ).isEqualTo(GetShippingDocumentsAction::getShippingDocuments.javaMethod)
    }

    @Test
    fun `API methods should go to the set send reminders handler`() {
        assertThat(
            webActionHandlerTester.handlerFor(
                method = "POST",
                path = "/api/v3/shipping/shipments/anyShipmentToken/set-send-reminders",
                mediaType = MediaType.APPLICATION_JSON,
            ),
        ).isEqualTo(SetSendRemindersAction::setSendReminders.javaMethod)
    }
}
