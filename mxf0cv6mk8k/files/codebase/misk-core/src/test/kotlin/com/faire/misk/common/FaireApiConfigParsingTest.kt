package com.faire.misk.common

import com.faire.core.http.FaireApiConfig
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea.AWS_INFRA
import misk.config.Config
import misk.config.MiskConfig
import misk.resources.MemoryResourceLoaderBackend
import misk.resources.ResourceLoader
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import wisp.deployment.TESTING
import java.io.File

@TagProductArea(AWS_INFRA)
internal class FaireApiConfigParsingTest {
    data class SampleServiceConfig(
        val backend_default_timeouts: FaireApiConfig,
        val backend_custom_timeouts: FaireApiConfig,
    ) : Config

    @Test
    fun `MiskConfig deserializes nested FaireApiConfig with both defaults and explicit overrides`() {
        val resourceLoader = ResourceLoader(
            mapOf("classpath:" to MemoryResourceLoaderBackend()),
        )
        resourceLoader.put(
            "classpath:/sample_app-common.yaml",
            """
            backend_default_timeouts:
              host: "http://backend-web"
            backend_custom_timeouts:
              host: "http://orders-web"
              read_timeout_seconds: 12
              write_timeout_seconds: 15
              connect_timeout_seconds: 3
            """.trimIndent(),
        )

        val parsed = MiskConfig.load<SampleServiceConfig>(
            appName = "sample_app",
            deployment = TESTING,
            overrideFiles = listOf<File>(),
            resourceLoader = resourceLoader,
        )

        assertThat(parsed.backend_default_timeouts).isEqualTo(
            FaireApiConfig(
                host = "http://backend-web",
                read_timeout_seconds = 30,
                write_timeout_seconds = 30,
                connect_timeout_seconds = 1,
            ),
        )
        assertThat(parsed.backend_custom_timeouts).isEqualTo(
            FaireApiConfig(
                host = "http://orders-web",
                read_timeout_seconds = 12,
                write_timeout_seconds = 15,
                connect_timeout_seconds = 3,
            ),
        )
    }
}
