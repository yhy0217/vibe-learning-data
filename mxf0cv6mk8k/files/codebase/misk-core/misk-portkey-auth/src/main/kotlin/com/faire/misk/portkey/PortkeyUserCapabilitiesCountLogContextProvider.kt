package com.faire.misk.portkey

import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.scope.ActionScoped
import misk.web.mdc.LogContextProvider
import java.util.Optional
import javax.servlet.http.HttpServletRequest

@Singleton
internal class PortkeyUserCapabilitiesCountLogContextProvider @Inject constructor(
    private val portkeyUser: ActionScoped<Optional<PortkeyUser>>,
) : LogContextProvider {
    override fun get(request: HttpServletRequest): String? {
        return portkeyUser.get()
            .map { it.capabilities.size.toString() }
            .orElse(null)
    }
}
