package com.faire.carts

import com.faire.api.isIllegalArgumentException
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.InformationMessage
import com.faire.proto.data.ProtoInsiderCheckoutMessage
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.INSIDER)
internal class InsiderCheckoutMessageTest {
    private val message = InformationMessage(type = InformationMessage.Type.INSIDER_UPSELL)

    @Test
    fun `round-trips every kind through the RPC proto`() {
        val messages = InsiderMessageKind.entries.map { InsiderCheckoutMessage(message = message, kind = it) }

        assertThat(messages.map { it.toProto().toDomain() }).containsExactlyElementsOf(messages)
    }

    @Test
    fun `throws when the RPC message has an unknown kind`() {
        assertThatThrownBy {
            ProtoInsiderCheckoutMessage(message = message, kind = ProtoInsiderCheckoutMessage.Kind.KIND_UNKNOWN).toDomain()
        }.isIllegalArgumentException("Insider checkout message has no kind")
    }
}
