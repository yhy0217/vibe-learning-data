package com.faire.shipping.email

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.email.EmailTemplate
import com.faire.email.OutgoingEmailSender
import com.faire.shipping.TestShippingAppModule
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.SHIPPING)
internal class ShippingEmailSenderTest {
    @MiskTestModule
    val module = TestShippingAppModule()

    @Inject
    lateinit var emailSender: OutgoingEmailSender

    @Test
    fun `can inject EmailSender`() {
        assertThat(emailSender).isNotNull()
    }

    @Test
    fun `can create email using fake sender`() {
        // Given a test template and idempotence token
        val template = EmailTemplate.RESET_PASSWORD
        val idempotenceToken = "test-shipping-email"

        // When creating an email
        val result = emailSender.sendNow(
            template = template,
            idempotenceToken = idempotenceToken,
            data = null,
        )

        // Then the email is created successfully
        assertThat(result).isNotNull()
    }
}
