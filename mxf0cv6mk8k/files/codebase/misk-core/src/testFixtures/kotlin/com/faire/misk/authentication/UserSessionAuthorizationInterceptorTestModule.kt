package com.faire.misk.authentication

import com.faire.common.test.ForTests
import com.faire.core.misk.inject.KAbstractModule
import com.google.inject.multibindings.Multibinder
import misk.web.NetworkInterceptor

/**
 * Installs the real [UserSessionAuthorizationInterceptor] into a [com.faire.misk.testers.BaseUserTester]'s
 * `@ForTests` network interceptor list, so tests that use a tester (which normally bypasses network
 * interceptors) can assert real 401/403 behavior for `@UserSession` / `@RequiredCapabilities`-gated actions.
 *
 * Adds the binding via the raw Guice [Multibinder] (not the `multibind` Kotlin extension), since callers
 * such as [com.faire.carts.TestCartsAppModule] already declare the `@ForTests` `List<NetworkInterceptor.Factory>`
 * binding themselves; re-declaring it here would collide.
 */
class UserSessionAuthorizationInterceptorTestModule : KAbstractModule() {
    override fun configure() {
        Multibinder.newSetBinder(binder(), NetworkInterceptor.Factory::class.java, ForTests::class.java)
            .addBinding()
            .to(UserSessionAuthorizationInterceptor.Factory::class.java)
    }
}
