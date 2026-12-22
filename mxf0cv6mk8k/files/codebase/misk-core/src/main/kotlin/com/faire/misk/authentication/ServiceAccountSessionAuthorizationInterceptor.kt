package com.faire.misk.authentication

import com.faire.api.ApiException
import com.faire.capabilities.AiToolsServiceAccountChecker
import com.faire.capabilities.ServiceAccount
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionDataProvider
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.Action
import misk.web.NetworkChain
import misk.web.NetworkInterceptor
import misk.web.PathPattern

private val logger = Logger.getLogger(ProductArea.AUTH)

/**
 * Rejects requests made by service accounts.
 *
 * Also see [ServiceAccountSessionAuthorizerFilterFactory].
 */
internal class ServiceAccountSessionAuthorizationInterceptor private constructor(
    private val sessionDataProvider: SessionDataProvider,
    private val actionScopedPathPattern: ActionScopedOptional<PathPattern>,
) : NetworkInterceptor {
    private val bypassableServiceAccounts =
        AiToolsServiceAccountChecker.AI_TOOLS_SERVICE_ACCOUNTS + ServiceAccount.SEARCH_EVALUATION_TOOLS

    override fun intercept(chain: NetworkChain) {
        val sessionData = sessionDataProvider.get()
        val pathTemplate = actionScopedPathPattern.getOrThrow().pattern

        val isValidBypass = bypassableServiceAccounts.any { serviceAccount ->
            ServiceAccount.isServiceAccount(
                sessionData = sessionData,
                serviceAccount = serviceAccount,
            )
        }

        if (!isValidBypass && sessionData?.isServiceAccount == true) {
            logger.info("Denying access for service account ${sessionData.serviceAccountName} call to $pathTemplate")
            throw ApiException.forbidden()
        }

        chain.proceed(chain.httpCall)
    }

    @Singleton
    internal class Factory @Inject constructor(
        private val sessionDataProvider: SessionDataProvider,
        private val actionScopedPathPattern: ActionScopedOptional<PathPattern>,
    ) : NetworkInterceptor.Factory {
        override fun create(action: Action): NetworkInterceptor {
            return ServiceAccountSessionAuthorizationInterceptor(
                sessionDataProvider = sessionDataProvider,
                actionScopedPathPattern = actionScopedPathPattern,
            )
        }
    }
}
