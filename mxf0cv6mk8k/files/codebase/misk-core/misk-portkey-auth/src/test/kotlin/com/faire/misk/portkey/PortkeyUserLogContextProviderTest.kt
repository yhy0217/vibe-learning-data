package com.faire.misk.portkey

import com.faire.capabilities.proto.CapabilityEnum
import com.faire.core.email.EmailAddress
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import io.mockk.mockk
import misk.scope.ActionScoped
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.util.Optional

private const val JANE_DOE_EMAIL_SHA256 = "e9b1ba61dceed6ecb23bbad50e5f5259b570e5b9dd5de589dac93ab9d5b4598f"

@TagProductArea(ProductArea.AUTH)
internal class PortkeyUserLogContextProviderTest {
    @Test
    fun `portkey users are logged as the sha256 hex of their email`() {
        val portkeyUser = PortkeyUser(EmailAddress("jane.doe@faire.com"))

        assertThat(emailHash(Optional.of(portkeyUser))).isEqualTo(JANE_DOE_EMAIL_SHA256)
    }

    @Test
    fun `requests without a portkey user log nothing`() {
        assertThat(emailHash(Optional.empty())).isNull()
        assertThat(capabilitiesCount(Optional.empty())).isNull()
    }

    @Test
    fun `portkey users log the count of resolved capabilities`() {
        val portkeyUser = PortkeyUser(
            email = EmailAddress("jane.doe@faire.com"),
            capabilities = setOf(CapabilityEnum.VIEW_RELEASE_TOOL, CapabilityEnum.OPERATE_RELEASE_TOOL),
        )

        assertThat(capabilitiesCount(Optional.of(portkeyUser))).isEqualTo("2")
    }

    private fun emailHash(portkeyUser: Optional<PortkeyUser>): String? {
        return PortkeyUserEmailHashLogContextProvider(ActionScoped.of(portkeyUser)).get(mockk())
    }

    private fun capabilitiesCount(portkeyUser: Optional<PortkeyUser>): String? {
        return PortkeyUserCapabilitiesCountLogContextProvider(ActionScoped.of(portkeyUser)).get(mockk())
    }
}
