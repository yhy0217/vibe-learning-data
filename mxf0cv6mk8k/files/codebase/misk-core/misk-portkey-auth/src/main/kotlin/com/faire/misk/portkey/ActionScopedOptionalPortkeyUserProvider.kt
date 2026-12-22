package com.faire.misk.portkey

import com.faire.capabilities.proto.CapabilityEnum
import com.faire.common.mapNotNullToSet
import com.faire.core.email.EmailAddress
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.MiskCaller
import misk.scope.ActionScoped
import misk.scope.ActionScopedProvider
import java.util.Optional

@Singleton
internal class ActionScopedOptionalPortkeyUserProvider @Inject constructor(
    private val caller: ActionScoped<MiskCaller?>,
) : ActionScopedProvider<Optional<PortkeyUser>> {
    override fun get(): Optional<PortkeyUser> {
        val miskCaller = caller.get() ?: return Optional.empty()
        if (PortkeyUserAuthModule.CAPABILITY_PORTKEY_USER !in miskCaller.capabilities) return Optional.empty()
        val email = EmailAddress.parseFaireEmployeeEmailAddress(miskCaller.user) ?: return Optional.empty()
        val capabilities = miskCaller.capabilities.mapNotNullToSet { CAPABILITIES_BY_NAME[it] }
        return Optional.of(PortkeyUser(email = email, capabilities = capabilities))
    }
}

private val CAPABILITIES_BY_NAME: Map<String, CapabilityEnum> =
    CapabilityEnum.entries.associateBy { it.name }
