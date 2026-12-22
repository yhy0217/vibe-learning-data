package com.faire.exclusivity

import com.faire.address.AddressFixtures
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.core.event.TestEventBus
import com.faire.core.jobqueue.JobRequiresOptInForTest.Category.LAYOUT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.users.RetailerUserTester
import com.faire.retailers.RetailerZipCodeProtector
import com.faire.test.RunJobs
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

@MiskTest(startService = true)
@TagProductArea(ProductArea.EXCLUSIVITY)
internal class LayoutProtectedZipCodeHibernateEventListenerTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var zipCodeProtector: RetailerZipCodeProtector

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var clock: TestClock

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `protected zip code cache is invalidated on zip code create`() {
        val retailerUser = retailerUserTesterFactory.create(
            bestPostalCode = AddressFixtures.USA_ADDRESS_SAN_FRANCISCO.postalCode!!,
        )
        val protectedZipCode1 = Token.generate<TokenType.PROTECTED_ZIP_CODE>()
        val brandToken1 = Token.generate<TokenType.BRAND>()
        eventBus.simulatePublish(
            ProtectedZipCodeEvent(
                version = 0L,
                token = protectedZipCode1,
                brandToken = brandToken1,
                zipCode = AddressFixtures.USA_ADDRESS_SAN_FRANCISCO.postalCode!!,
                retailerToken = null,
                expiresAt = null,
            ),
        )

        // Verify that the cache is initially invalidated for the retailer
        assertThat(zipCodeProtector.getBrands(retailerUser.token)).containsExactly(brandToken1)

        val protectedZipCode2 = Token.generate<TokenType.PROTECTED_ZIP_CODE>()
        val brandToken2 = Token.generate<TokenType.BRAND>()
        eventBus.simulatePublish(
            ProtectedZipCodeEvent(
                version = 0L,
                token = protectedZipCode2,
                brandToken = brandToken2,
                zipCode = AddressFixtures.USA_ADDRESS_SAN_FRANCISCO.postalCode!!,
                retailerToken = null,
                expiresAt = null,
            ),
        )

        // Verify that a new brand is added and cache is invalidated for the retailer
        assertThat(zipCodeProtector.getBrands(retailerUser.token)).containsExactlyInAnyOrder(brandToken1, brandToken2)
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `protected zip code cache is invalidated on zip code column update`() {
        val retailerUser1 = retailerUserTesterFactory.create(
            bestPostalCode = AddressFixtures.USA_ADDRESS_SAN_FRANCISCO.postalCode!!,
        )
        val protectedZipCode1 = Token.generate<TokenType.PROTECTED_ZIP_CODE>()
        val brandToken1 = Token.generate<TokenType.BRAND>()
        eventBus.simulatePublish(
            ProtectedZipCodeEvent(
                version = 0L,
                token = protectedZipCode1,
                brandToken = brandToken1,
                zipCode = AddressFixtures.USA_ADDRESS_SAN_FRANCISCO.postalCode!!,
                retailerToken = null,
                expiresAt = null,
            ),
        )

        val retailerUser2 = retailerUserTesterFactory.create(
            bestPostalCode = AddressFixtures.USA_ADDRESS_INDIANAPOLIS.postalCode!!,
        )
        val protectedZipCode2 = Token.generate<TokenType.PROTECTED_ZIP_CODE>()
        val brandToken2 = Token.generate<TokenType.BRAND>()
        eventBus.simulatePublish(
            ProtectedZipCodeEvent(
                version = 0L,
                token = protectedZipCode2,
                brandToken = brandToken2,
                zipCode = AddressFixtures.USA_ADDRESS_INDIANAPOLIS.postalCode!!,
                retailerToken = null,
                expiresAt = null,
            ),
        )

        // Verify that the cache is initially invalidated for the retailers
        assertThat(zipCodeProtector.getBrands(retailerUser1.token)).containsExactly(brandToken1)
        assertThat(zipCodeProtector.getBrands(retailerUser2.token)).containsExactly(brandToken2)

        eventBus.simulatePublish(
            ProtectedZipCodeEvent(
                version = 0L,
                token = protectedZipCode1,
                brandToken = brandToken1,
                zipCode = AddressFixtures.USA_ADDRESS_INDIANAPOLIS.postalCode!!,
                retailerToken = null,
                expiresAt = null,
            ),
        )

        eventBus.simulatePublish(
            ProtectedZipCodeEvent(
                version = 0L,
                token = protectedZipCode2,
                brandToken = brandToken2,
                zipCode = AddressFixtures.USA_ADDRESS_SAN_FRANCISCO.postalCode!!,
                retailerToken = null,
                expiresAt = null,
            ),
        )

        // Verify that the cache is updated after the zip code column is updated
        assertThat(zipCodeProtector.getBrands(retailerUser1.token)).containsExactly(brandToken2)
        assertThat(zipCodeProtector.getBrands(retailerUser2.token)).containsExactly(brandToken1)
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `protected zip code cache is invalidated on expiresAt column update from past to null`() {
        val retailerUser = retailerUserTesterFactory.create(
            bestPostalCode = AddressFixtures.USA_ADDRESS_SAN_FRANCISCO.postalCode!!,
        )
        val protectedZipCode = Token.generate<TokenType.PROTECTED_ZIP_CODE>()
        val brandToken = Token.generate<TokenType.BRAND>()
        eventBus.simulatePublish(
            ProtectedZipCodeEvent(
                version = 0L,
                token = protectedZipCode,
                brandToken = brandToken,
                zipCode = AddressFixtures.USA_ADDRESS_SAN_FRANCISCO.postalCode!!,
                retailerToken = null,
                expiresAt = clock.currentDateTime().plusMinutes(5),
            ),
        )

        // Verify that the cache is initially invalidated for the retailer
        clock.advance(10, TimeUnit.MINUTES)
        assertThat(zipCodeProtector.getBrands(retailerUser.token)).isEmpty()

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

        // Verify that the cache is invalidated and the brand is added
        assertThat(zipCodeProtector.getBrands(retailerUser.token)).containsExactly(brandToken)
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `protected zip code cache is invalidated on expiresAt column update from past to future`() {
        val retailerUser = retailerUserTesterFactory.create(
            bestPostalCode = AddressFixtures.USA_ADDRESS_SAN_FRANCISCO.postalCode!!,
        )
        val protectedZipCode = Token.generate<TokenType.PROTECTED_ZIP_CODE>()
        val brandToken = Token.generate<TokenType.BRAND>()
        eventBus.simulatePublish(
            ProtectedZipCodeEvent(
                version = 0L,
                token = protectedZipCode,
                brandToken = brandToken,
                zipCode = AddressFixtures.USA_ADDRESS_SAN_FRANCISCO.postalCode!!,
                retailerToken = null,
                expiresAt = clock.currentDateTime().plusMinutes(5),
            ),
        )

        // Verify that the cache is initially invalidated for the retailer
        clock.advance(10, TimeUnit.MINUTES)
        assertThat(zipCodeProtector.getBrands(retailerUser.token)).isEmpty()

        eventBus.simulatePublish(
            ProtectedZipCodeEvent(
                version = 0L,
                token = protectedZipCode,
                brandToken = brandToken,
                zipCode = AddressFixtures.USA_ADDRESS_SAN_FRANCISCO.postalCode!!,
                retailerToken = null,
                expiresAt = clock.currentDateTime().plusDays(10),
            ),
        )

        // Verify that the cache is invalidated and the brand is added
        assertThat(zipCodeProtector.getBrands(retailerUser.token)).containsExactly(brandToken)
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `protected zip code cache is invalidated on expiresAt column update from null to past`() {
        val retailerUser = retailerUserTesterFactory.create(
            bestPostalCode = AddressFixtures.USA_ADDRESS_SAN_FRANCISCO.postalCode!!,
        )
        val protectedZipCode = Token.generate<TokenType.PROTECTED_ZIP_CODE>()
        val brandToken = Token.generate<TokenType.BRAND>()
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
            ProtectedZipCodeEvent(
                version = 0L,
                token = protectedZipCode,
                brandToken = brandToken,
                zipCode = AddressFixtures.USA_ADDRESS_SAN_FRANCISCO.postalCode!!,
                retailerToken = null,
                expiresAt = clock.currentDateTime().minusDays(10),
            ),
        )

        // Verify that the cache is invalidated and the brand is added
        assertThat(zipCodeProtector.getBrands(retailerUser.token)).isEmpty()
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `protected zip code cache is invalidated on expiresAt column update from future to past`() {
        val retailerUser = retailerUserTesterFactory.create(
            bestPostalCode = AddressFixtures.USA_ADDRESS_SAN_FRANCISCO.postalCode!!,
        )
        val protectedZipCode = Token.generate<TokenType.PROTECTED_ZIP_CODE>()
        val brandToken = Token.generate<TokenType.BRAND>()
        eventBus.simulatePublish(
            ProtectedZipCodeEvent(
                version = 0L,
                token = protectedZipCode,
                brandToken = brandToken,
                zipCode = AddressFixtures.USA_ADDRESS_SAN_FRANCISCO.postalCode!!,
                retailerToken = null,
                expiresAt = clock.currentDateTime().plusDays(10),
            ),
        )

        // Verify that the cache is initially invalidated for the retailer
        assertThat(zipCodeProtector.getBrands(retailerUser.token)).containsExactly(brandToken)

        eventBus.simulatePublish(
            ProtectedZipCodeEvent(
                version = 0L,
                token = protectedZipCode,
                brandToken = brandToken,
                zipCode = AddressFixtures.USA_ADDRESS_SAN_FRANCISCO.postalCode!!,
                retailerToken = null,
                expiresAt = clock.currentDateTime().minusDays(10),
            ),
        )

        // Verify that the cache is invalidated and the brand is added
        assertThat(zipCodeProtector.getBrands(retailerUser.token)).isEmpty()
    }
}
