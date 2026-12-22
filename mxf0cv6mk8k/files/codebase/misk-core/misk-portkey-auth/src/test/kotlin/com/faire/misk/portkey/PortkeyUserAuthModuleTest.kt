package com.faire.misk.portkey

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.secret_config_vars.FakeSecretConfigVars
import com.faire.secret_config_vars.SecretConfigKey
import com.faire.secret_config_vars.SecretConfigKeyData
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.AUTH)
internal class PortkeyUserAuthModuleTest {
    @Test
    fun `the secret is read from the configured key on every request`() {
        val secretConfigVars = FakeSecretConfigVars()
        val secret = PortkeyUserAuthModule(TestSecretKey.PORTKEY_SECRET).providePortkeyUserSecret(secretConfigVars)

        val unset = secret.get()
        secretConfigVars.overrideSecret(TestSecretKey.PORTKEY_SECRET, "rotated")

        assertThat(unset).isNull()
        assertThat(secret.get()?.secureCompare("rotated")).isTrue()
    }

    private enum class TestSecretKey : SecretConfigKey by SecretConfigKeyData("Test Portkey secret.", "", ProductArea.AUTH) {
        PORTKEY_SECRET,
    }
}
