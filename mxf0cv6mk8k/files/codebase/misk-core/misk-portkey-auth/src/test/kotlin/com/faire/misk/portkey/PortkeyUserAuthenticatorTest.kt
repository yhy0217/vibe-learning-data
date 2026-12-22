package com.faire.misk.portkey

import com.faire.capabilities.AdminTeamConfiguration
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.common.RedactedString
import com.faire.core.email.EmailAddress
import com.faire.core.env.Env
import com.faire.core.env.RealEnv
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.vendor.okta.FakeOktaUserGroupsClient
import com.faire.vendor.okta.OktaUserGroupsException
import misk.MiskCaller
import misk.scope.ActionScoped
import misk.web.FakeHttpCall
import okhttp3.Headers
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource

private const val SECRET = "test-portkey-secret"
private const val FAIRE_CLAIMS = """{"email":"Jane.Doe@faire.com"}"""
private val JANE_EMAIL = EmailAddress("jane.doe@faire.com")
private val CONTRACTOR_EMAIL = EmailAddress("jane.contractor@ext.faire.com")
private val TOOLS2_ENV = RealEnv.create(Env.TOOLS2)

@TagProductArea(ProductArea.AUTH)
internal class PortkeyUserAuthenticatorTest {
    private val fakeOktaClient = FakeOktaUserGroupsClient()

    @BeforeEach
    fun setUp() {
        fakeOktaClient.reset()
        fakeOktaClient.setActiveUserGroups(JANE_EMAIL, setOf())
    }

    @Test
    fun `a matching secret and active faire user produce a portkey user caller`() {
        val caller = authenticate(configuredSecret = SECRET, presentedSecret = SECRET, claims = FAIRE_CLAIMS)

        assertThat(caller).isEqualTo(
            MiskCaller(user = "jane.doe@faire.com", capabilities = setOf(PortkeyUserAuthModule.CAPABILITY_PORTKEY_USER)),
        )
    }

    @Test
    fun `okta groups from OktaUserGroupsClient populate CapabilityEnum names while unsigned claim groups are ignored`() {
        val viewerGroup = AdminTeamConfiguration.ADMIN_RELEASE_TOOL_VIEWER.fullTeamName(TOOLS2_ENV)
        val operatorGroup = AdminTeamConfiguration.ADMIN_RELEASE_TOOL_OPERATOR.fullTeamName(TOOLS2_ENV)
        fakeOktaClient.setActiveUserGroups(JANE_EMAIL, setOf(viewerGroup, "Everyone"))

        val caller = authenticate(
            configuredSecret = SECRET,
            presentedSecret = SECRET,
            claims = """{"email":"Jane.Doe@faire.com","groups":["$operatorGroup"]}""",
        )

        assertThat(caller!!.capabilities).containsExactlyInAnyOrder(
            PortkeyUserAuthModule.CAPABILITY_PORTKEY_USER,
            CapabilityEnum.VIEW_RELEASE_TOOL.name,
        )
        assertThat(scopedPortkeyUser(caller)!!.capabilities).containsExactly(
            CapabilityEnum.VIEW_RELEASE_TOOL,
        )
    }

    @Test
    fun `inactive or missing okta user is rejected`() {
        fakeOktaClient.setInactiveOrNotFound(JANE_EMAIL)

        val caller = authenticate(configuredSecret = SECRET, presentedSecret = SECRET, claims = FAIRE_CLAIMS)

        assertThat(caller).isNull()
    }

    @Test
    fun `transient okta lookup failure rejects the request`() {
        fakeOktaClient.failWith(OktaUserGroupsException("Okta unavailable", statusCode = 503))

        val caller = authenticate(configuredSecret = SECRET, presentedSecret = SECRET, claims = FAIRE_CLAIMS)

        assertThat(caller).isNull()
    }

    @ParameterizedTest
    @ValueSource(strings = ["", "   "])
    fun `a blank configured secret rejects every request without calling Okta`(configuredSecret: String) {
        assertRejectedWithoutOktaCall(
            configuredSecret = configuredSecret,
            presentedSecret = configuredSecret,
        )
    }

    @Test
    fun `an unset secret rejects every request without calling Okta`() {
        assertRejectedWithoutOktaCall(configuredSecret = null, presentedSecret = SECRET)
    }

    @Test
    fun `a missing secret header is rejected without calling Okta`() {
        assertRejectedWithoutOktaCall(configuredSecret = SECRET, presentedSecret = null)
    }

    @ParameterizedTest
    @ValueSource(strings = ["wrong-secret", "${SECRET}x", "test-portkey-secre"])
    fun `a wrong secret is rejected without calling Okta`(presentedSecret: String) {
        assertRejectedWithoutOktaCall(configuredSecret = SECRET, presentedSecret = presentedSecret)
    }

    @Test
    fun `missing claims are rejected without calling Okta`() {
        assertRejectedWithoutOktaCall(configuredSecret = SECRET, claims = null)
    }

    @Test
    fun `ext faire claims produce a portkey user caller`() {
        fakeOktaClient.setActiveUserGroups(CONTRACTOR_EMAIL, setOf())
        val caller = authenticate(
            configuredSecret = SECRET,
            presentedSecret = SECRET,
            claims = """{"email":"Jane.Contractor@EXT.Faire.com"}""",
        )

        assertThat(caller).isEqualTo(
            MiskCaller(
                user = "jane.contractor@ext.faire.com",
                capabilities = setOf(PortkeyUserAuthModule.CAPABILITY_PORTKEY_USER),
            ),
        )
    }

    @ParameterizedTest
    @ValueSource(strings = ["jane@notfaire.com", "jane@sub.faire.com", "jane@sub.ext.faire.com"])
    fun `non faire claims are rejected without calling Okta`(email: String) {
        assertRejectedWithoutOktaCall(
            configuredSecret = SECRET,
            claims = """{"email":"$email"}""",
        )
    }

    @Test
    fun `portkey user is exposed only for portkey callers`() {
        val portkeyCaller = MiskCaller(
            user = "jane.doe@faire.com",
            capabilities = setOf(PortkeyUserAuthModule.CAPABILITY_PORTKEY_USER),
        )
        val ssoCaller = MiskCaller(user = "jane.doe@faire.com", capabilities = setOf("verified-internal-user"))

        assertThat(scopedPortkeyUser(portkeyCaller)!!.email.emailAddress).isEqualTo("jane.doe@faire.com")
        assertThat(scopedPortkeyUser(ssoCaller)).isNull()
        assertThat(scopedPortkeyUser(MiskCaller(service = "mcp-bot"))).isNull()
        assertThat(scopedPortkeyUser(null)).isNull()
    }

    private fun assertRejectedWithoutOktaCall(
        configuredSecret: String?,
        presentedSecret: String? = SECRET,
        claims: String? = FAIRE_CLAIMS,
    ) {
        val caller = authenticate(
            configuredSecret = configuredSecret,
            presentedSecret = presentedSecret,
            claims = claims,
        )

        assertThat(caller).isNull()
        assertThat(fakeOktaClient.lookupCount.get()).isEqualTo(0)
    }

    private fun authenticate(
        configuredSecret: String?,
        presentedSecret: String? = SECRET,
        claims: String? = FAIRE_CLAIMS,
    ): MiskCaller? {
        val headersBuilder = Headers.Builder()
        if (presentedSecret != null) {
            headersBuilder.add(PortkeyUserAuthModule.PORTKEY_SECRET_HEADER, presentedSecret)
        }
        if (claims != null) {
            headersBuilder.add(PortkeyUserAuthModule.USER_CLAIMS_HEADER, claims)
        }
        val headers = headersBuilder.build()
        val authenticator = PortkeyUserAuthenticator(
            currentHttpCall = ActionScoped.of(FakeHttpCall(requestHeaders = headers)),
            secret = PortkeyUserSecret { configuredSecret?.let(::RedactedString) },
            claimsParser = PortkeyUserClaimsParser(),
            userGroupsResolver = PortkeyUserGroupsResolver(fakeOktaClient),
            teamEnvironment = PortkeyTeamEnvironment(TOOLS2_ENV),
            adminTeamResolver = AdminTeamResolver(),
        )
        return authenticator.getAuthenticatedCaller()
    }

    private fun scopedPortkeyUser(caller: MiskCaller?): PortkeyUser? {
        return ActionScopedOptionalPortkeyUserProvider(ActionScoped.of(caller)).get().orElse(null)
    }
}
