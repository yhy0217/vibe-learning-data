package com.faire.vendor.ups

import com.faire.core.env.Env
import com.faire.core.env.RealEnv
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.SHIPPING)
internal class UpsSftpEnvAccessTest {
    @Test
    fun `only production and test may connect to UPS SFTP`() {
        val allowed = Env.AllEnvs.filter { RealEnv(it, it).canConnectToUpsSftp }

        assertThat(allowed).containsExactlyInAnyOrder(Env.PRODUCTION, Env.TEST)
    }

    @Test
    fun `prerelease may not connect to UPS SFTP`() {
        // Prerelease is not covered by `isStagingOnly`, which is how it previously reached the real
        // ftp2.ups.com and had the shared account disconnected for bad authentication attempts.
        assertThat(RealEnv(Env.PRERELEASE, Env.PRERELEASE).canConnectToUpsSftp).isFalse()
    }

    @Test
    fun `tools may not connect to UPS SFTP even though it reports as production`() {
        val tools = RealEnv(Env.TOOLS, Env.TOOLS)

        assertThat(tools.isProduction).isTrue()
        assertThat(tools.canConnectToUpsSftp).isFalse()
    }
}
