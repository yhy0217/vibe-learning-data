package com.faire.misk.portkey

import com.faire.capabilities.AdminTeamConfiguration
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.common.flatMapToSet
import com.faire.core.env.Env
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Resolves [AdminTeamConfiguration] entries and their [CapabilityEnum] grants by
 * [AdminTeamConfiguration.fullTeamName] (for example Okta `App-FaireAdmin-<InfraName>-<ShortTeamName>` display names).
 *
 * Holds at most one environment index in memory across the JVM at a time and references each enum entry's existing
 * [AdminTeamConfiguration.capabilities] set directly instead of copying capability sets.
 */
@Singleton
internal class AdminTeamResolver @Inject constructor() {
    fun findByFullTeamName(env: Env, fullTeamName: String): AdminTeamConfiguration? {
        return indexFor(env).teamsByFullTeamName[fullTeamName]
    }

    fun resolveCapabilities(env: Env, fullTeamNames: Collection<String>): Set<CapabilityEnum> {
        if (fullTeamNames.isEmpty()) return setOf()
        val teamsByFullName = indexFor(env).teamsByFullTeamName
        val matches = fullTeamNames.mapNotNull { teamsByFullName[it]?.capabilities }
        return when (matches.size) {
            0 -> setOf()
            1 -> matches.single()
            else -> matches.flatMapToSet { it }
        }
    }

    companion object {
        private val indexLock = Any()

        @Volatile
        private var cachedIndex: EnvTeamIndex? = null

        internal fun cachedEnvNameForTesting(): String? = cachedIndex?.envName

        private fun indexFor(env: Env): EnvTeamIndex {
            val current = cachedIndex
            if (current != null && current.matches(env)) return current
            return synchronized(indexLock) {
                val rechecked = cachedIndex
                if (rechecked != null && rechecked.matches(env)) {
                    rechecked
                } else {
                    val built = buildIndex(env)
                    cachedIndex = built
                    built
                }
            }
        }

        private fun buildIndex(env: Env): EnvTeamIndex {
            val teamsByFullTeamName = AdminTeamConfiguration.entries
                .filter { it.appliesToEnv(env) }
                .associateBy { it.fullTeamName(env) }
            return EnvTeamIndex(
                envName = env.name,
                infrastructureName = env.infrastructureName,
                teamsByFullTeamName = teamsByFullTeamName,
            )
        }

        private class EnvTeamIndex(
            val envName: String,
            val infrastructureName: String,
            val teamsByFullTeamName: Map<String, AdminTeamConfiguration>,
        ) {
            fun matches(env: Env): Boolean =
                envName == env.name && infrastructureName == env.infrastructureName
        }
    }
}
