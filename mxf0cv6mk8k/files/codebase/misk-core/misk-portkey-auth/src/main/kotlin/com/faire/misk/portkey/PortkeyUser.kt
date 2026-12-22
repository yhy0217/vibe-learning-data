package com.faire.misk.portkey

import com.faire.capabilities.proto.CapabilityEnum
import com.faire.core.email.EmailAddress

/**
 * The `@faire.com` or `@ext.faire.com` user that Portkey forwarded the current request for, verified by
 * [PortkeyUserAuthModule], together with the [CapabilityEnum] set resolved from their Okta `App-FaireAdmin-*` group
 * memberships.
 */
data class PortkeyUser(
    val email: EmailAddress,
    val capabilities: Set<CapabilityEnum> = setOf(),
)
