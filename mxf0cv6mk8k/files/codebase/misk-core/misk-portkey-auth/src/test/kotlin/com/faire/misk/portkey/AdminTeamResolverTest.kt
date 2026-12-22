package com.faire.misk.portkey

import com.faire.capabilities.AdminTeamConfiguration
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.core.env.Env
import com.faire.core.env.RealEnv
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.MethodSource

@TagProductArea(ProductArea.AUTH)
internal class AdminTeamResolverTest {
    private val resolver = AdminTeamResolver()

    @Test
    fun `resolves AdminTeamConfiguration and capabilities for matching environment groups`() {
        val tools2Env = RealEnv.create(Env.TOOLS2)
        val prodEnv = RealEnv.create(Env.PRODUCTION)
        val viewerGroup = AdminTeamConfiguration.ADMIN_RELEASE_TOOL_VIEWER.fullTeamName(tools2Env)
        val operatorGroup = AdminTeamConfiguration.ADMIN_RELEASE_TOOL_OPERATOR.fullTeamName(tools2Env)
        val explorerGroup = AdminTeamConfiguration.ADMIN_DATABASE_EXPLORER.fullTeamName(tools2Env)
        val prodViewerGroup = AdminTeamConfiguration.ADMIN_RELEASE_TOOL_VIEWER.fullTeamName(prodEnv)

        assertThat(resolver.findByFullTeamName(tools2Env, viewerGroup))
            .isEqualTo(AdminTeamConfiguration.ADMIN_RELEASE_TOOL_VIEWER)
        assertThat(resolver.resolveCapabilities(tools2Env, setOf(operatorGroup)))
            .isSameAs(AdminTeamConfiguration.ADMIN_RELEASE_TOOL_OPERATOR.capabilities)
        assertThat(resolver.resolveCapabilities(tools2Env, setOf("unmapped", prodViewerGroup))).isEmpty()
        assertThat(resolver.resolveCapabilities(tools2Env, setOf(viewerGroup, explorerGroup)))
            .containsExactlyInAnyOrder(
                CapabilityEnum.VIEW_RELEASE_TOOL,
                CapabilityEnum.DATABASE_EXPLORER,
                CapabilityEnum.DB_EXPLORER,
            )
    }

    @Test
    fun `holds a single environment index in memory across instances`() {
        val tools2Env = RealEnv.create(Env.TOOLS2)
        val prodEnv = RealEnv.create(Env.PRODUCTION)

        AdminTeamResolver().findByFullTeamName(tools2Env, AdminTeamConfiguration.ADMIN_FAIRE_WORKER.fullTeamName(tools2Env))
        assertThat(AdminTeamResolver.cachedEnvNameForTesting()).isEqualTo(Env.TOOLS2)

        assertThat(AdminTeamResolver().findByFullTeamName(prodEnv, AdminTeamConfiguration.ADMIN_RISK_OPS.fullTeamName(prodEnv)))
            .isEqualTo(AdminTeamConfiguration.ADMIN_RISK_OPS)
        assertThat(AdminTeamResolver.cachedEnvNameForTesting()).isEqualTo(Env.PRODUCTION)
    }

    @ParameterizedTest
    @MethodSource("allEnvs")
    fun `there is maximum of one AdminTeamConfiguration per fullTeamName per Env`(envName: String) {
        val env = RealEnv.create(envName)
        val duplicates = AdminTeamConfiguration.entries
            .filter { it.appliesToEnv(env) }
            .groupBy { it.fullTeamName(env) }
            .filterValues { it.size > 1 }
        assertThat(duplicates)
            .withFailMessage("Duplicate AdminTeamConfiguration fullTeamName in $envName: $duplicates")
            .isEmpty()
    }

    companion object {
        @JvmStatic
        fun allEnvs(): Collection<String> = Env.AllEnvs
    }
}
