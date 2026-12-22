package com.faire.misk.testers

import javassist.util.proxy.MethodFilter
import java.lang.reflect.Method

internal object SkipFinalizeMethodFilter : MethodFilter {
    override fun isHandled(method: Method): Boolean = method.name != "finalize"
}

/**
 * Represents exactly one of the following:
 * - User (logged-out, retailer, brand, admin)
 * - Robot (such as Oncrawl bot, or another scraper)
 * - Service (such as backend calling in to search)
 */
interface AuthenticatedTester {
    fun <T : Any> wrapAuthenticated(target: T): T
}
