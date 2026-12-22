package com.faire.layout.replication

import com.faire.address.AddressFixtures
import com.faire.brand.relationships.BrandRelationshipEvent
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.core.event.TestEventBus
import com.faire.core.jobqueue.JobRequiresOptInForTest.Category.LAYOUT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionToken
import com.faire.core.time.TestClock
import com.faire.direct.PendingBrandRelationshipValidDurationProvider.Companion.PENDING_BRAND_RELATIONSHIP_VALID_DURATION_DAYS
import com.faire.exclusivity.ProtectedZipCodeEvent
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.persistence.BrandRelationshipQueries
import com.faire.layout.persistence.DbBrandRelationship
import com.faire.layout.persistence.DbBrandRelationshipTable
import com.faire.layout.users.RetailerUserTester
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.BrandRelationship
import com.faire.proto.data.BrandRelationship.ConfirmationReason
import com.faire.proto.data.BrandRelationshipActivity
import com.faire.retailers.RetailerZipCodeProtector
import com.faire.test.RunJobs
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.LAYOUT_SERVICE)
internal class BrandRelationshipEventConsumerTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var zipCodeProtector: RetailerZipCodeProtector

    @Test
    fun `inserting and updating`() {
        val retailerToken = Token.generate<RETAILER>()
        val brandTokens: List<Token<BRAND>> = listOf(
            Token.generate(),
            Token.generate(),
        )

        var version = 0L

        for (brandToken in brandTokens) {
            eventBus.simulatePublish(
                BrandRelationshipEvent(
                    brandRelationshipToken = Token.generate(),
                    brandToken = brandToken,
                    retailerToken = retailerToken,
                    confirmedAt = clock.currentDateTime(),
                    refreshedAt = clock.currentDateTime(),
                    reason = BrandRelationship.Reason.ELEVATE,
                    confirmationReason = null,
                    version = version++,
                ),
            )
        }

        transactor.callPrimaryReadOnly { session ->
            // confirmedAt is not null
            assertThat(
                BrandRelationshipQueries.filterBrandsWithFaireDirectRelationships(
                    session = session,
                    brandTokens = brandTokens,
                    retailerToken = retailerToken,
                    now = clock.currentDateTime(),
                ),
            ).containsExactlyInAnyOrderElementsOf(brandTokens)
        }

        eventBus.simulatePublish(
            BrandRelationshipEvent(
                brandRelationshipToken = Token.generate(),
                brandToken = brandTokens.first(),
                retailerToken = retailerToken,
                confirmedAt = null,
                refreshedAt = clock.currentDateTime(),
                expiresAt = clock.currentDateTime().minusDays(1),
                reason = BrandRelationship.Reason.ELEVATE,
                confirmationReason = null,
                version = ++version,
            ),
        )

        // No retailer - ignored.
        eventBus.simulatePublish(
            BrandRelationshipEvent(
                brandRelationshipToken = Token.generate(),
                brandToken = brandTokens.first(),
                retailerToken = null,
                confirmedAt = clock.currentDateTime(),
                refreshedAt = clock.currentDateTime(),
                reason = BrandRelationship.Reason.ELEVATE,
                confirmationReason = null,
                version = ++version,
            ),
        )

        transactor.callPrimaryReadOnly { session ->
            // first brandToken is not confirmed, and its expiresAt is in the past
            assertThat(
                BrandRelationshipQueries.filterBrandsWithFaireDirectRelationships(
                    session = session,
                    brandTokens = brandTokens,
                    retailerToken = retailerToken,
                    now = clock.currentDateTime(),
                ),
            ).containsExactlyInAnyOrderElementsOf(brandTokens.drop(1))
        }
    }

    @Test
    fun `filterBrandsWithFaireDirectRelationships includes a relationship with a null expiresAt as indefinite`() {
        val retailerToken = Token.generate<RETAILER>()
        val brandToken = Token.generate<BRAND>()
        publishBrandRelationship(brandToken = brandToken, retailerToken = retailerToken, expiresAt = null)

        transactor.callPrimaryReadOnly { session ->
            assertThat(
                BrandRelationshipQueries.filterBrandsWithFaireDirectRelationships(
                    session = session,
                    brandTokens = listOf(brandToken),
                    retailerToken = retailerToken,
                    now = clock.currentDateTime(),
                ),
            ).containsExactly(brandToken)
        }
    }

    @Test
    fun `filterBrandsWithFaireDirectRelationships excludes a relationship whose expiresAt is in the past`() {
        val retailerToken = Token.generate<RETAILER>()
        val brandToken = Token.generate<BRAND>()
        publishBrandRelationship(
            brandToken = brandToken,
            retailerToken = retailerToken,
            expiresAt = clock.currentDateTime().minusDays(1),
        )

        transactor.callPrimaryReadOnly { session ->
            assertThat(
                BrandRelationshipQueries.filterBrandsWithFaireDirectRelationships(
                    session = session,
                    brandTokens = listOf(brandToken),
                    retailerToken = retailerToken,
                    now = clock.currentDateTime(),
                ),
            ).isEmpty()
        }
    }

    @Test
    fun `hasNonExpiredOrConfirmedByRetailer treats a null expiresAt as indefinite`() {
        val retailerToken = Token.generate<RETAILER>()
        val brandToken = Token.generate<BRAND>()
        publishBrandRelationship(brandToken = brandToken, retailerToken = retailerToken, expiresAt = null)

        transactor.callPrimaryReadOnly { session ->
            assertThat(
                BrandRelationshipQueries.hasNonExpiredOrConfirmedByRetailer(
                    session = session,
                    retailerToken = retailerToken,
                    now = clock.currentDateTime(),
                ),
            ).isTrue()
        }
    }

    @Test
    fun `hasNonExpiredOrConfirmedByRetailer treats a past expiresAt as expired`() {
        val retailerToken = Token.generate<RETAILER>()
        val brandToken = Token.generate<BRAND>()
        publishBrandRelationship(
            brandToken = brandToken,
            retailerToken = retailerToken,
            expiresAt = clock.currentDateTime().minusDays(1),
        )

        transactor.callPrimaryReadOnly { session ->
            assertThat(
                BrandRelationshipQueries.hasNonExpiredOrConfirmedByRetailer(
                    session = session,
                    retailerToken = retailerToken,
                    now = clock.currentDateTime(),
                ),
            ).isFalse()
        }
    }

    @Test
    fun `findNonExpiredByUserSessionBySessionToken treats a null expiresAt as indefinite`() {
        val retailerToken = Token.generate<RETAILER>()
        val brandToken = Token.generate<BRAND>()
        val userSessionToken = SessionToken.create()
        publishBrandRelationship(
            brandToken = brandToken,
            retailerToken = retailerToken,
            expiresAt = null,
            userSessionToken = userSessionToken,
        )

        transactor.callPrimaryReadOnly { session ->
            val now = clock.currentDateTime()
            assertThat(
                BrandRelationshipQueries.findNonExpiredByUserSessionBySessionToken(
                    session = session,
                    userSessionToken = userSessionToken,
                    brandToken = brandToken,
                    reasons = listOf(BrandRelationship.Reason.ELEVATE),
                    now = now,
                ),
            ).hasSize(1)
        }
    }

    @Test
    fun `findNonExpiredByUserSessionBySessionToken treats a past expiresAt as expired`() {
        val retailerToken = Token.generate<RETAILER>()
        val brandToken = Token.generate<BRAND>()
        val userSessionToken = SessionToken.create()
        publishBrandRelationship(
            brandToken = brandToken,
            retailerToken = retailerToken,
            expiresAt = clock.currentDateTime().minusDays(1),
            userSessionToken = userSessionToken,
        )

        transactor.callPrimaryReadOnly { session ->
            val now = clock.currentDateTime()
            assertThat(
                BrandRelationshipQueries.findNonExpiredByUserSessionBySessionToken(
                    session = session,
                    userSessionToken = userSessionToken,
                    brandToken = brandToken,
                    reasons = listOf(BrandRelationship.Reason.ELEVATE),
                    now = now,
                ),
            ).isEmpty()
        }
    }

    @Test
    fun `inserting should have the correct content`() {
        val retailerToken = Token.generate<RETAILER>()
        val brandToken = Token.generate<BRAND>()
        val confirmedAt = clock.currentDateTime()
        val refreshedAt = clock.currentDateTime().plusDays(1)
        val reason = BrandRelationship.Reason.ELEVATE
        val confirmationReason = BrandRelationship.ConfirmationReason.SUPPORT
        val version = 0L
        val sourceBrandRelationshipActivityType = BrandRelationshipActivity.Type.QR_CODE
        val userSessionToken = SessionToken.create()

        eventBus.simulatePublish(
            BrandRelationshipEvent(
                brandRelationshipToken = Token.generate(),
                brandToken = brandToken,
                retailerToken = retailerToken,
                confirmedAt = confirmedAt,
                refreshedAt = refreshedAt,
                reason = reason,
                confirmationReason = confirmationReason,
                version = version,
                sourceBrandRelationshipActivityType = sourceBrandRelationshipActivityType,
                userSessionToken = userSessionToken,
            ),
        )

        transactor.callPrimaryReadOnly { session ->
            val dbBrandRelationship = session.createYawnCriteria(DbBrandRelationshipTable) { brandRelationships ->
                addEq(brandRelationships.cid, DbBrandRelationship.BrandRelationshipId(retailerToken, brandToken, reason))
            }.uniqueResult()!!
            with(dbBrandRelationship) {
                assertThat(this.cid).isEqualTo(DbBrandRelationship.BrandRelationshipId(retailerToken, brandToken, reason))
                assertThat(this.confirmedAt).isEqualTo(confirmedAt)
                assertThat(this.refreshedAt).isEqualTo(refreshedAt)
                assertThat(this.version).isEqualTo(version)
                assertThat(this.sourceBrandRelationshipActivityType).isEqualTo(BrandRelationshipActivity.Type.QR_CODE)
                assertThat(this.userSessionToken).isEqualTo(userSessionToken)
            }
        }
    }

    @Test
    fun `deleted flag is replicated on brand relationships`() {
        val retailerToken = Token.generate<RETAILER>()
        val brandToken = Token.generate<BRAND>()
        val confirmedAt = clock.currentDateTime()
        val refreshedAt = clock.currentDateTime().plusDays(1)
        val reason = BrandRelationship.Reason.ELEVATE
        val confirmationReason = BrandRelationship.ConfirmationReason.SUPPORT
        val version = 0L

        val brandRelationshipEvent = BrandRelationshipEvent(
            brandRelationshipToken = Token.generate(),
            brandToken = brandToken,
            retailerToken = retailerToken,
            confirmedAt = confirmedAt,
            refreshedAt = refreshedAt,
            reason = reason,
            confirmationReason = confirmationReason,
            version = version,
        )
        eventBus.simulatePublish(brandRelationshipEvent)

        transactor.callPrimaryReadOnly { session ->
            val dbBrandRelationship = session.createYawnCriteria(DbBrandRelationshipTable) { brandRelationships ->
                addEq(brandRelationships.cid, DbBrandRelationship.BrandRelationshipId(retailerToken, brandToken, reason))
            }.uniqueResult()!!
            with(dbBrandRelationship) {
                assertThat(this.deleted).isFalse()
            }
        }

        eventBus.simulatePublish(brandRelationshipEvent.copy(deleted = true))

        transactor.callPrimaryReadOnly { session ->
            val dbBrandRelationship = session.createYawnCriteria(DbBrandRelationshipTable) { brandRelationships ->
                addEq(brandRelationships.cid, DbBrandRelationship.BrandRelationshipId(retailerToken, brandToken, reason))
            }.uniqueResult()!!
            with(dbBrandRelationship) {
                assertThat(this.deleted).isTrue()
            }
        }
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `exclusivity cache is invalidated on brand relationship insert`() {
        val retailerUser = retailerUserTesterFactory.create(
            bestPostalCode = AddressFixtures.USA_ADDRESS_SAN_FRANCISCO.postalCode!!,
        )

        val brandRelationshipToken = Token.generate<TokenType.BRAND_RELATIONSHIP>()
        val brandToken = Token.generate<TokenType.BRAND>()

        val protectedZipCode = Token.generate<TokenType.PROTECTED_ZIP_CODE>()
        eventBus.simulatePublish(
            ProtectedZipCodeEvent(
                version = 0L,
                token = protectedZipCode,
                brandToken = brandToken,
                zipCode = AddressFixtures.USA_ADDRESS_SAN_FRANCISCO.postalCode!!,
                retailerToken = null,
                expiresAt = null,
            ),
        )

        // Verify that the cache is initially invalidated for the retailer
        assertThat(zipCodeProtector.getBrands(retailerUser.token)).containsExactly(brandToken)

        eventBus.simulatePublish(
            BrandRelationshipEvent(
                version = 0L,
                brandRelationshipToken = brandRelationshipToken,
                retailerToken = retailerUser.token,
                brandToken = brandToken,
                reason = BrandRelationship.Reason.ELEVATE,
                confirmationReason = ConfirmationReason.SIGNED_UP,
                refreshedAt = clock.currentDateTime(),
                expiresAt = clock.currentDateTime().plusDays(PENDING_BRAND_RELATIONSHIP_VALID_DURATION_DAYS.toInt()),
                confirmedAt = null,
            ),
        )

        // Verify that the cache is invalidated after the relationship is created and brand is no longer blocked
        assertThat(zipCodeProtector.getBrands(retailerUser.token)).isEmpty()
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `exclusivity cache is invalidated on brand relationship update`() {
        val retailerUser = retailerUserTesterFactory.create(
            bestPostalCode = AddressFixtures.USA_ADDRESS_SAN_FRANCISCO.postalCode!!,
        )

        val brandRelationshipToken = Token.generate<TokenType.BRAND_RELATIONSHIP>()
        val brandToken = Token.generate<TokenType.BRAND>()

        val protectedZipCode = Token.generate<TokenType.PROTECTED_ZIP_CODE>()
        eventBus.simulatePublish(
            ProtectedZipCodeEvent(
                version = 0L,
                token = protectedZipCode,
                brandToken = brandToken,
                zipCode = AddressFixtures.USA_ADDRESS_SAN_FRANCISCO.postalCode!!,
                retailerToken = null,
                expiresAt = null,
            ),
        )

        // Verify that the cache is initially invalidated for the retailer
        assertThat(zipCodeProtector.getBrands(retailerUser.token)).containsExactly(brandToken)

        eventBus.simulatePublish(
            BrandRelationshipEvent(
                version = 0L,
                brandRelationshipToken = brandRelationshipToken,
                retailerToken = retailerUser.token,
                brandToken = brandToken,
                reason = BrandRelationship.Reason.PRE_EXISTING,
                confirmationReason = ConfirmationReason.SIGNED_UP,
                refreshedAt = clock.currentDateTime(),
                expiresAt = clock.currentDateTime().plusDays(PENDING_BRAND_RELATIONSHIP_VALID_DURATION_DAYS.toInt()),
                confirmedAt = null,
            ),
        )

        // Verify that brand is still blocked
        assertThat(zipCodeProtector.getBrands(retailerUser.token)).containsExactly(brandToken)

        // Update the brand relationship to ELEVATE
        eventBus.simulatePublish(
            BrandRelationshipEvent(
                version = 0L,
                brandRelationshipToken = brandRelationshipToken,
                retailerToken = retailerUser.token,
                brandToken = brandToken,
                reason = BrandRelationship.Reason.ELEVATE,
                confirmationReason = ConfirmationReason.SIGNED_UP,
                refreshedAt = clock.currentDateTime(),
                expiresAt = clock.currentDateTime().plusDays(PENDING_BRAND_RELATIONSHIP_VALID_DURATION_DAYS.toInt()),
                confirmedAt = null,
            ),
        )

        // Verify that the cache is invalidated after the relationship is updated and brand is no longer blocked
        assertThat(zipCodeProtector.getBrands(retailerUser.token)).isEmpty()
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `exclusivity cache is invalidated on brand relationship delete`() {
        val retailerUser = retailerUserTesterFactory.create(
            bestPostalCode = AddressFixtures.USA_ADDRESS_SAN_FRANCISCO.postalCode!!,
        )

        val brandRelationshipToken = Token.generate<TokenType.BRAND_RELATIONSHIP>()
        val brandToken = Token.generate<TokenType.BRAND>()

        val protectedZipCode = Token.generate<TokenType.PROTECTED_ZIP_CODE>()
        eventBus.simulatePublish(
            ProtectedZipCodeEvent(
                version = 0L,
                token = protectedZipCode,
                brandToken = brandToken,
                zipCode = AddressFixtures.USA_ADDRESS_SAN_FRANCISCO.postalCode!!,
                retailerToken = null,
                expiresAt = null,
            ),
        )

        // Verify that the cache is initially invalidated for the retailer
        assertThat(zipCodeProtector.getBrands(retailerUser.token)).containsExactly(brandToken)

        eventBus.simulatePublish(
            BrandRelationshipEvent(
                version = 0L,
                brandRelationshipToken = brandRelationshipToken,
                retailerToken = retailerUser.token,
                brandToken = brandToken,
                reason = BrandRelationship.Reason.ELEVATE,
                confirmationReason = ConfirmationReason.SIGNED_UP,
                refreshedAt = clock.currentDateTime(),
                expiresAt = clock.currentDateTime().plusDays(PENDING_BRAND_RELATIONSHIP_VALID_DURATION_DAYS.toInt()),
                confirmedAt = null,
            ),
        )

        // Verify that the cache is invalidated after the relationship is inserted and brand is no longer blocked
        assertThat(zipCodeProtector.getBrands(retailerUser.token)).isEmpty()

        // Update the brand relationship to delete it
        eventBus.simulatePublish(
            BrandRelationshipEvent(
                version = 0L,
                brandRelationshipToken = brandRelationshipToken,
                retailerToken = retailerUser.token,
                brandToken = brandToken,
                reason = BrandRelationship.Reason.ELEVATE,
                confirmationReason = ConfirmationReason.SIGNED_UP,
                refreshedAt = clock.currentDateTime(),
                expiresAt = clock.currentDateTime().plusDays(PENDING_BRAND_RELATIONSHIP_VALID_DURATION_DAYS.toInt()),
                confirmedAt = null,
                deleted = true,
            ),
        )

        // Verify that the cache is initially invalidated and brand is blocked again
        assertThat(zipCodeProtector.getBrands(retailerUser.token)).containsExactly(brandToken)
    }

    private fun publishBrandRelationship(
        brandToken: Token<BRAND>,
        retailerToken: Token<RETAILER>,
        expiresAt: DateTime?,
        userSessionToken: SessionToken? = null,
    ) {
        eventBus.simulatePublish(
            BrandRelationshipEvent(
                brandRelationshipToken = Token.generate(),
                brandToken = brandToken,
                retailerToken = retailerToken,
                confirmedAt = null,
                refreshedAt = clock.currentDateTime(),
                expiresAt = expiresAt,
                reason = BrandRelationship.Reason.ELEVATE,
                confirmationReason = null,
                userSessionToken = userSessionToken,
                version = 0L,
            ),
        )
    }
}
