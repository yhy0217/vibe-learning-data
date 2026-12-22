package com.faire.misk.portkey

import com.faire.core.email.EmailAddress
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.test.MetricAssert
import com.faire.core.observability.metrics.test.TestMetricsExtension
import com.faire.misk.portkey.metrics.PortkeyUserGroupsLookupMetric
import com.faire.misk.portkey.metrics.PortkeyUserGroupsLookupMetric.Outcome
import com.faire.vendor.okta.FakeOktaUserGroupsClient
import com.faire.vendor.okta.OktaUserGroupsException
import org.assertj.core.api.Assertions.assertThat
import org.eclipse.jetty.http.HttpStatus
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

private val JANE_EMAIL = EmailAddress("jane.doe@faire.com")
private const val VIEWER_GROUP = "App-FaireAdmin-Tools2-ReleaseToolViewer"
private const val OPERATOR_GROUP = "App-FaireAdmin-Tools2-ReleaseToolOperator"

@TagProductArea(ProductArea.AUTH)
@ExtendWith(TestMetricsExtension::class)
internal class PortkeyUserGroupsResolverTest {
    private val fakeOktaClient = FakeOktaUserGroupsClient()
    private val resolver = PortkeyUserGroupsResolver(fakeOktaClient)

    @BeforeEach
    fun setUp() {
        fakeOktaClient.reset()
    }

    @Test
    fun `filters active groups to App-FaireAdmin prefix`() {
        fakeOktaClient.setActiveUserGroups(
            JANE_EMAIL,
            setOf("Everyone", VIEWER_GROUP, "Engineering", OPERATOR_GROUP),
        )

        val resolved = resolver.resolve(EmailAddress("Jane.Doe@Faire.COM"))

        assertThat(resolved).isEqualTo(
            PortkeyResolvedUserGroups.Active(setOf(VIEWER_GROUP, OPERATOR_GROUP)),
        )
        assertThat(fakeOktaClient.lookupCount.get()).isEqualTo(1)
        assertOutcomeCount(Outcome.ACTIVE, 1)
    }

    @Test
    fun `returns empty admin group set when active user has no App-FaireAdmin groups`() {
        fakeOktaClient.setActiveUserGroups(JANE_EMAIL, setOf("Everyone", "Engineering"))

        val resolved = resolver.resolve(JANE_EMAIL)

        assertThat(resolved).isEqualTo(PortkeyResolvedUserGroups.Active(setOf()))
        assertOutcomeCount(Outcome.ACTIVE, 1)
    }

    @Test
    fun `returns InactiveOrNotFound when user is inactive or missing in Okta`() {
        fakeOktaClient.setInactiveOrNotFound(JANE_EMAIL)

        val resolved = resolver.resolve(JANE_EMAIL)

        assertThat(resolved).isEqualTo(PortkeyResolvedUserGroups.InactiveOrNotFound)
        assertOutcomeCount(Outcome.INACTIVE, 1)
    }

    @Test
    fun `returns LookupFailed and distinguishes HTTP 429 rate limits from other Okta failures`() {
        fakeOktaClient.failWith(
            OktaUserGroupsException(
                "Okta user groups lookup failed with HTTP 503",
                statusCode = HttpStatus.SERVICE_UNAVAILABLE_503,
            ),
        )
        val serverError = resolver.resolve(JANE_EMAIL)

        fakeOktaClient.failWith(
            OktaUserGroupsException(
                "Okta user groups lookup failed with HTTP 429",
                statusCode = HttpStatus.TOO_MANY_REQUESTS_429,
            ),
        )
        val rateLimited = resolver.resolve(JANE_EMAIL)

        fakeOktaClient.setActiveUserGroups(JANE_EMAIL, setOf(VIEWER_GROUP))
        fakeOktaClient.failWith(null)
        val recovered = resolver.resolve(JANE_EMAIL)

        assertThat(serverError).isEqualTo(PortkeyResolvedUserGroups.LookupFailed)
        assertThat(rateLimited).isEqualTo(PortkeyResolvedUserGroups.LookupFailed)
        assertThat(recovered).isEqualTo(PortkeyResolvedUserGroups.Active(setOf(VIEWER_GROUP)))
        assertOutcomeCount(Outcome.ERROR, 1)
        assertOutcomeCount(Outcome.RATE_LIMITED, 1)
        assertOutcomeCount(Outcome.ACTIVE, 1)
    }

    private fun assertOutcomeCount(outcome: Outcome, count: Int) {
        MetricAssert.assertThatMetric(PortkeyUserGroupsLookupMetric)
            .withLabels(PortkeyUserGroupsLookupMetric.Labels.OUTCOME withValue outcome)
            .hasCountOf(count)
    }
}
