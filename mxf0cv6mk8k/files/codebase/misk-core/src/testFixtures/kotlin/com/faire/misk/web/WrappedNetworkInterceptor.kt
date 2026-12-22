package com.faire.misk.web

import misk.Action
import misk.ApplicationInterceptor
import misk.Chain
import misk.web.HttpCall
import misk.web.NetworkChain
import misk.web.NetworkInterceptor
import misk.web.actions.WebAction

/**
 * Similar to [misk.web.RequestBridgeInterceptor], this class is a bridge between
 * network interceptors and application interceptors.
 *
 * Wrapping [NetworkInterceptor]s is easier than [misk.web.RequestBridgeInterceptor]
 * because we don't require any logic other than simply running the interceptors.
 * Also, we can reuse [WebAction.asChain] which is public (while [misk.web.RealNetworkChain] is internal).
 */
internal class WrappedNetworkInterceptor(
    private val action: Action,
    private val networkInterceptor: NetworkInterceptor,
) : ApplicationInterceptor {
    override fun intercept(chain: Chain): Any {
        val networkChainEmulator = NetworkChainEmulator(action, chain)
        networkInterceptor.intercept(networkChainEmulator)
        return networkChainEmulator.result
    }
}

private class NetworkChainEmulator(
    override val action: Action,
    private val chain: Chain,
) : NetworkChain {
    override val webAction = chain.action
    override val httpCall = chain.httpCall

    lateinit var result: Any

    override fun proceed(httpCall: HttpCall) {
        result = chain.proceed(chain.args)
    }
}
