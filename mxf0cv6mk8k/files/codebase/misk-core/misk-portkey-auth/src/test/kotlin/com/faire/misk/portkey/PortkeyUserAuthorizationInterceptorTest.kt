package com.faire.misk.portkey

import com.faire.api.isIllegalStateException
import com.faire.api.isInstanceOf
import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.AuthzUtility
import com.google.inject.Guice
import misk.Chain
import misk.MiskCaller
import misk.asAction
import misk.exceptions.UnauthenticatedException
import misk.exceptions.UnauthorizedException
import misk.scope.ActionScoped
import misk.web.DispatchMechanism
import misk.web.Get
import misk.web.HttpCall
import misk.web.actions.WebAction
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.slf4j.MDC
import kotlin.reflect.KFunction

private const val EMAIL = "jane.doe@faire.com"

@TagProductArea(ProductArea.AUTH)
internal class PortkeyUserAuthorizationInterceptorTest {
    private val authzUtility: AuthzUtility = Guice.createInjector().getInstance(AuthzUtility::class.java)
    private val viewerAction = ViewerEndpointAction::get.asAction(DispatchMechanism.GET)

    @BeforeEach
    @AfterEach
    fun clearMdc() {
        MDC.clear()
    }

    @Test
    fun `allows portkey caller holding required capabilities and records AuthzUtility audit fields`() {
        val interceptor = createFactory(portkeyCaller(CapabilityEnum.VIEW_RELEASE_TOOL)).create(viewerAction)!!
        val chain = FakeChain(ViewerEndpointAction(), ViewerEndpointAction::get) { "ok" }

        assertThat(interceptor.intercept(chain)).isEqualTo("ok")
        assertThat(MDC.get("session.authz.performed_by")).isEqualTo(AuthzUtility.AuthzPerformedBy.Capabilities.name)
        assertThat(MDC.get("session.authz.checks.capabilities")).isEqualTo(CapabilityEnum.VIEW_RELEASE_TOOL.name)
        assertThat(MDC.get("session.authz.missing.capabilities")).isNull()
        assertThat(MDC.get("session.authz.allowed")).isEqualTo("true")
    }

    @Test
    fun `rejects portkey caller missing required capability before invoking action body`() {
        val interceptor = createFactory(portkeyCaller()).create(viewerAction)!!

        assertThatThrownBy { interceptor.intercept(neverProceedingChain()) }
            .isInstanceOf<UnauthorizedException>()
            .hasMessage("Caller is not authorized")
        assertThat(MDC.get("session.authz.missing.capabilities")).isEqualTo(CapabilityEnum.VIEW_RELEASE_TOOL.name)
        assertThat(MDC.get("session.authz.allowed")).isEqualTo("false")
    }

    @Test
    fun `rejects unauthenticated or non-portkey callers before invoking action body`() {
        val unauthenticated = createFactory(null).create(viewerAction)!!
        val serviceCaller = MiskCaller(service = "pr-bot", capabilities = setOf(CapabilityEnum.VIEW_RELEASE_TOOL.name))
        val nonPortkey = createFactory(serviceCaller).create(viewerAction)!!

        assertThatThrownBy { unauthenticated.intercept(neverProceedingChain()) }
            .isInstanceOf<UnauthenticatedException>()
        assertThatThrownBy { nonPortkey.intercept(neverProceedingChain()) }
            .isInstanceOf<UnauthorizedException>()
            .hasMessage("Caller is not an authenticated Portkey user")
    }

    @Test
    fun `skips PortkeyUserAccess actions without RequiredCapabilities and fails fast when empty or on class`() {
        val factory = createFactory(null)
        val unannotated = UnannotatedPortkeyAction::get.asAction(DispatchMechanism.GET)
        val nonPortkey = NonPortkeyAction::get.asAction(DispatchMechanism.GET)
        val empty = EmptyCapabilitiesPortkeyAction::get.asAction(DispatchMechanism.GET)
        val classLevel = ClassCapabilitiesPortkeyAction::get.asAction(DispatchMechanism.GET)

        assertThat(factory.create(unannotated)).isNull()
        assertThat(factory.create(nonPortkey)).isNull()
        assertThatThrownBy { factory.create(empty) }.isIllegalStateException(
            "@RequiredCapabilities on @PortkeyUserAccess action ${empty.name} must not be empty",
        )
        assertThatThrownBy { factory.create(classLevel) }.isIllegalStateException(
            "@RequiredCapabilities on ClassCapabilitiesPortkeyAction must be on the @PortkeyUserAccess function, not the class",
        )
    }

    private fun neverProceedingChain(): Chain = FakeChain(ViewerEndpointAction(), ViewerEndpointAction::get) {
        throw AssertionError("Action body must not run when interceptor rejects")
    }

    private fun portkeyCaller(vararg capabilities: CapabilityEnum): MiskCaller = MiskCaller(
        user = EMAIL,
        capabilities = setOf(PortkeyUserAuthModule.CAPABILITY_PORTKEY_USER) + capabilities.map { it.name },
    )

    private fun createFactory(caller: MiskCaller?): PortkeyUserAuthorizationInterceptor.Factory =
        PortkeyUserAuthorizationInterceptor.Factory(ActionScoped.of(caller), authzUtility)

    private class ViewerEndpointAction : WebAction {
        @Get("/test/viewer")
        @PortkeyUserAccess
        @RequiredCapabilities([CapabilityEnum.VIEW_RELEASE_TOOL])
        fun get(): String = "ok"
    }

    private class UnannotatedPortkeyAction : WebAction {
        @Get("/test/unannotated")
        @PortkeyUserAccess
        fun get(): String = "ok"
    }

    private class NonPortkeyAction : WebAction {
        @Get("/test/non-portkey")
        @RequiredCapabilities([CapabilityEnum.VIEW_RELEASE_TOOL])
        fun get(): String = "ok"
    }

    private class EmptyCapabilitiesPortkeyAction : WebAction {
        @Get("/test/empty")
        @PortkeyUserAccess
        @RequiredCapabilities([])
        fun get(): String = "ok"
    }

    @RequiredCapabilities([CapabilityEnum.VIEW_RELEASE_TOOL])
    private class ClassCapabilitiesPortkeyAction : WebAction {
        @Get("/test/class-caps")
        @PortkeyUserAccess
        fun get(): String = "ok"
    }

    private class FakeChain(
        override val action: WebAction,
        override val function: KFunction<*>,
        private val block: () -> Any,
    ) : Chain {
        override val args: List<Any?> = listOf()
        override val httpCall: HttpCall get() = throw UnsupportedOperationException()
        override fun proceed(args: List<Any?>): Any = block()
    }
}
