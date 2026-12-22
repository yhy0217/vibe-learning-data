package com.faire.misk.web

import com.faire.core.inject.ActionScopedOptional
import com.faire.core.session.RequestInformation
import com.faire.webserver.ReservedSubdomains
import com.faire.webserver.subdomains.FaireDirectBrandAliasProvider
import jakarta.inject.Inject

class MiskFaireDirectBrandAliasProvider @Inject internal constructor(
    private val actionScopedRequestInformation: ActionScopedOptional<RequestInformation>,
    private val reservedSubdomains: ReservedSubdomains,
) : FaireDirectBrandAliasProvider {
    override fun get(): String? {
        val requestInfo = actionScopedRequestInformation.getIfInScope() ?: return null
        val requestedHost = requestInfo.currentUrl.host
        val hostSplits = requestedHost.split('.')

        // TODO(mgersh): check the list of valid subdomains by syncing from backend
        // We only want subdomains of faire.com
        if (hostSplits.size != 3 || hostSplits[1] != "faire") {
            return null
        }

        val subdomain = hostSplits[0]

        // No subdomain for reserved subdomains
        if (reservedSubdomains.isReservedSubdomainPath(subdomain)) return null

        return subdomain
    }
}
