package com.faire.layout.actions

import com.faire.app.AppHeaders
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.inject.ActionScoper
import com.faire.core.inject.typeLiteral
import com.faire.core.session.RequestInformation
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.inject.toKey
import java.util.Optional

@Singleton
internal class OriginatingClientRequestOverrides @Inject constructor(
    private val requestInformationProvider: ActionScopedOptional<RequestInformation>,
    private val actionScoper: ActionScoper,
) {
    fun <T> withOverrides(
        appOs: String?,
        customize: ((RequestInformation) -> RequestInformation)? = null,
        block: () -> T,
    ): T {
        if (appOs == null && customize == null) return block()

        val ambient = requestInformationProvider.getIfInScope() ?: return block()
        val withAppOs = if (appOs == null) {
            ambient
        } else {
            val headers = ambient.headers.newBuilder().removeAll(AppHeaders.APP_OS)
            if (appOs.isNotEmpty()) {
                headers.addUnsafeNonAscii(AppHeaders.APP_OS, appOs)
            }
            ambient.copy(headers = headers.build())
        }
        val overridden = customize?.invoke(withAppOs) ?: withAppOs
        return actionScoper.executeWithOverridingData(
            overridingData = mapOf(
                typeLiteral<Optional<RequestInformation>>().toKey() to Optional.of(overridden),
            ),
            block = block,
        )
    }
}
