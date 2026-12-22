package com.faire.misk.authentication

import com.faire.capabilities.proto.CapabilityEnum

/**
 * Mapping from an Okta group name to the set of capabilities granted to members of that group.
 */
data class SsoGroupCapabilityMapping(
    val oktaGroupName: String,
    val capabilities: Set<CapabilityEnum>,
)

/**
 * Configuration that tools services implement to declare which Okta groups map to which
 * [CapabilityEnum] capabilities. Services contribute mappings via Guice set-binding:
 *
 * ```
 * newSetBinder<SsoTeamsConfiguration>().addBinding().toInstance(object : SsoTeamsConfiguration {
 *     override val groupMappings = listOf(
 *         SsoGroupCapabilityMapping("tools-admins", setOf(CapabilityEnum.ADMIN_EDIT_BRANDS)),
 *     )
 * })
 * ```
 */
interface SsoTeamsConfiguration {
    val groupMappings: List<SsoGroupCapabilityMapping>
}
