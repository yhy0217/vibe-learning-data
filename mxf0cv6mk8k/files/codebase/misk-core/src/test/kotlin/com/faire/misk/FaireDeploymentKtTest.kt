package com.faire.misk

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import wisp.deployment.FakeEnvironmentVariableLoader

@TagProductArea(ProductArea.WEBSERVER)
internal class FaireDeploymentKtTest {
    @Test
    fun `test tools environment names`() {
        val envLoader = FakeEnvironmentVariableLoader(vars = mutableMapOf("ENVIRONMENT" to "tools"))
        val deployment = getDeploymentFromEnvironmentVariable(environmentVariableLoader = envLoader)
        with(deployment) {
            assertThat(name).isEqualTo("tools")
            assertThat(isProduction).isTrue()
            assertThat(isReal).isTrue()
            assertThat(isFake).isFalse()
            assertThat(isTest).isFalse()
            assertThat(isStaging).isFalse()
            assertThat(isLocalDevelopment).isFalse()
        }
    }

    @ParameterizedTest
    @ValueSource(strings = ["dev", "development", "staging", "production", "testing", "test", "Production", "STAGING"])
    fun `test wisp built-in environment names`(environmentValue: String) {
        val envLoader = FakeEnvironmentVariableLoader(vars = mutableMapOf("ENVIRONMENT" to environmentValue))
        val deployment = getDeploymentFromEnvironmentVariable(environmentVariableLoader = envLoader)
        val expectedDeployment = wisp.deployment.deployments[environmentValue.lowercase()]
        assertThat(deployment).isEqualTo(expectedDeployment)
    }

    @ParameterizedTest
    @ValueSource(strings = ["jack", "my_test", ""])
    fun `test other environment names defaults to development`(environmentValue: String) {
        val envLoader = FakeEnvironmentVariableLoader(vars = mutableMapOf("ENVIRONMENT" to environmentValue))
        val deployment = getDeploymentFromEnvironmentVariable(environmentVariableLoader = envLoader)

        with(deployment) {
            assertThat(name).isEqualTo("development")
            assertThat(isProduction).isFalse()
            assertThat(isReal).isFalse()
            assertThat(isFake).isTrue()
            assertThat(isTest).isFalse()
            assertThat(isStaging).isFalse()
            assertThat(isLocalDevelopment).isTrue()
        }
    }
}
