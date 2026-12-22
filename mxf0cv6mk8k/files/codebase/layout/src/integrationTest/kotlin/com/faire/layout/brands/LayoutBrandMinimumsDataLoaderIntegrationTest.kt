package com.faire.layout.brands

import com.faire.brand.BrandMinimums
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.USER
import com.faire.core.cache.TestCacheInvalidator
import com.faire.core.email.EmailAddress
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.proto.data.BrandCustomer
import io.opentracing.mock.MockTracer
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.Duration

private const val OWNER_EMAIL = "ShopOwner@example.com"
private const val NEW_OWNER_EMAIL = "other@example.com"
private const val GUEST_EMAIL = "guest@example.com"
private const val ACCOUNT_CACHE_PREFIX = "BrandMinimums.retailerAccountBrandCustomersCache_"

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_CORE)
internal class LayoutBrandMinimumsDataLoaderIntegrationTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var loader: BrandMinimums.DataLoader

    @Inject
    private lateinit var brandMinimums: BrandMinimums

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var cacheInvalidator: TestCacheInvalidator

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var tracer: MockTracer

    @Test
    fun `each replication batch invalidates the affected retailers in one call`() {
        val retailers = List(2) { testSetupHelper.createRetailer() }
        val users = retailers.map { testSetupHelper.createUser(it.token) }
        val teammate = testSetupHelper.createUser(retailers.first().token)
        tracer.reset()

        eventBus.simulatePublishBatch(
            (users + teammate).map { it.copy(version = it.version + 1, emailAddress = EmailAddress(OWNER_EMAIL)) },
        )
        eventBus.simulatePublishBatch(
            retailers.zip(users) { retailer, owner ->
                retailer.copy(version = retailer.version + 1, ownerTokens = listOf(owner.token))
            },
        )

        val invalidations = tracer.finishedSpans().filter { span ->
            span.operationName() == "cache.invalidate_all" &&
                span.tags()["cache.name"].toString().startsWith(ACCOUNT_CACHE_PREFIX)
        }
        assertThat(invalidations.map { it.tags()["cache.key_count"] }).containsExactly(2, 2)
    }

    @Test
    fun `a late owner user event refreshes the cached miss without another brand customer event`() {
        val owner = Token.generate<USER>()
        val retailer = testSetupHelper.createRetailer(ownerTokens = listOf(owner))
        val brand = Token.generate<BRAND>()
        testSetupHelper.createBrandCustomer(brand, OWNER_EMAIL, retailerToken = retailer.token)
        assertThat(brandMinimums.getCachedAccountBrands(retailer.token)).isEmpty()

        testSetupHelper.createUser(retailer.token, owner, emailAddress = OWNER_EMAIL)

        assertThat(brandMinimums.getCachedAccountBrands(retailer.token)).containsExactly(brand.id)
    }

    @Test
    fun `replicating a linked account refreshes cached misses and deletions in Layout`() {
        val retailer = createRetailerWithOwner(OWNER_EMAIL)
        assertThat(brandMinimums.getCachedAccountBrands(retailer)).isEmpty()
        assertThat(cacheInvalidator.doesCacheExistInDistributedCacheRegistry(ACCOUNT_CACHE_PREFIX)).isTrue()

        val brand = Token.generate<BRAND>()
        val customer = testSetupHelper.createBrandCustomer(brand, OWNER_EMAIL, retailerToken = retailer)
        assertThat(brandMinimums.getCachedAccountBrands(retailer)).containsExactly(brand.id)

        testSetupHelper.updateBrandCustomer(customer.token) { it.copy(deleted = true) }
        assertThat(brandMinimums.getCachedAccountBrands(retailer)).isEmpty()
    }

    @Test
    fun `unrelated user and retailer edits preserve a cached miss until the owner email changes`() {
        val owner = Token.generate<USER>()
        val retailer = testSetupHelper.createRetailer(ownerTokens = listOf(owner))
        val user = testSetupHelper.createUser(retailer.token, owner, emailAddress = OWNER_EMAIL)
        assertThat(brandMinimums.getCachedAccountBrands(retailer.token)).isEmpty()
        testSetupHelper.createBrandCustomer(Token.generate(), OWNER_EMAIL, retailerToken = null)
        val brand = Token.generate<BRAND>()
        testSetupHelper.createBrandCustomer(brand, OWNER_EMAIL.lowercase(), retailerToken = null)

        val renamedUser = testSetupHelper.updateUser(user) { it.copy(firstName = "Alex") }
        testSetupHelper.updateRetailer(retailer.token) { it.copy(name = "New shop name") }
        assertThat(brandMinimums.getCachedAccountBrands(retailer.token)).isEmpty()

        testSetupHelper.updateUser(renamedUser) { it.copy(emailAddress = EmailAddress(OWNER_EMAIL.lowercase())) }
        assertThat(brandMinimums.getCachedAccountBrands(retailer.token)).containsExactly(brand.id)
    }

    @Test
    fun `stale user and retailer events cannot evict a cached miss`() {
        val owner = Token.generate<USER>()
        val retailer = testSetupHelper.createRetailer(ownerTokens = listOf(owner))
        val user = testSetupHelper.createUser(retailer.token, owner, emailAddress = OWNER_EMAIL)
        assertThat(brandMinimums.getCachedAccountBrands(retailer.token)).isEmpty()
        testSetupHelper.createBrandCustomer(Token.generate(), OWNER_EMAIL, retailerToken = null)

        eventBus.simulatePublish(user.copy(version = user.version - 1, emailAddress = EmailAddress(NEW_OWNER_EMAIL)))
        eventBus.simulatePublish(retailer.copy(version = retailer.version - 1, ownerTokens = listOf()))

        assertThat(brandMinimums.getCachedAccountBrands(retailer.token)).isEmpty()
    }

    @Test
    fun `changing a user's retailer refreshes both links even when the email is unchanged`() {
        val owner = Token.generate<USER>()
        val previous = testSetupHelper.createRetailer(ownerTokens = listOf(owner)).token
        val current = testSetupHelper.createRetailer(ownerTokens = listOf(owner)).token
        val user = testSetupHelper.createUser(previous, owner, emailAddress = OWNER_EMAIL)
        assertThat(brandMinimums.getCachedAccountBrands(previous)).isEmpty()
        assertThat(brandMinimums.getCachedAccountBrands(current)).isEmpty()
        val brand = Token.generate<BRAND>()
        testSetupHelper.createBrandCustomer(brand, OWNER_EMAIL, retailerToken = null)

        testSetupHelper.updateUser(user) { it.copy(retailerToken = current) }

        assertThat(brandMinimums.getCachedAccountBrands(previous)).containsExactly(brand.id)
        assertThat(brandMinimums.getCachedAccountBrands(current)).containsExactly(brand.id)
    }

    @Test
    fun `an unlinked upload becomes visible when the cached miss expires after one day`() {
        val retailer = createRetailerWithOwner(OWNER_EMAIL)
        assertThat(brandMinimums.getCachedAccountBrands(retailer)).isEmpty()

        val brand = Token.generate<BRAND>()
        testSetupHelper.createBrandCustomer(brand, OWNER_EMAIL, retailerToken = null)
        clock.advance(Duration.ofDays(1).minusSeconds(1))
        assertThat(brandMinimums.getCachedAccountBrands(retailer)).isEmpty()

        clock.advance(Duration.ofSeconds(2))
        assertThat(brandMinimums.getCachedAccountBrands(retailer)).containsExactly(brand.id)
    }

    @Test
    fun `reassignment refreshes the new retailer immediately and the previous retailer on expiry`() {
        val previous = createRetailerWithOwner(OWNER_EMAIL)
        val current = createRetailerWithOwner(NEW_OWNER_EMAIL)
        val brand = Token.generate<BRAND>()
        val customer = testSetupHelper.createBrandCustomer(brand, OWNER_EMAIL, retailerToken = previous)
        assertThat(brandMinimums.getCachedAccountBrands(previous)).containsExactly(brand.id)
        assertThat(brandMinimums.getCachedAccountBrands(current)).isEmpty()

        testSetupHelper.updateBrandCustomer(customer.token) {
            it.copy(retailerToken = current, emailAddress = NEW_OWNER_EMAIL)
        }
        assertThat(brandMinimums.getCachedAccountBrands(current)).containsExactly(brand.id)
        assertThat(brandMinimums.getCachedAccountBrands(previous)).containsExactly(brand.id)

        clock.advance(Duration.ofDays(1).plusSeconds(1))
        assertThat(brandMinimums.getCachedAccountBrands(previous)).isEmpty()
    }

    @Test
    fun `matches only explicitly uploaded accounts for the exact owner email even without a linked retailer`() {
        val retailer = createRetailerWithOwner(OWNER_EMAIL)
        val brand = Token.generate<BRAND>()
        testSetupHelper.createBrandCustomer(brand, OWNER_EMAIL, retailerToken = null)
        testSetupHelper.createBrandCustomer(Token.generate(), OWNER_EMAIL.lowercase())
        testSetupHelper.createBrandCustomer(Token.generate(), OWNER_EMAIL, type = BrandCustomer.Type.LEAD)
        testSetupHelper.createBrandCustomer(Token.generate(), OWNER_EMAIL, source = BrandCustomer.Source.MARKETPLACE)
        val deleted = testSetupHelper.createBrandCustomer(Token.generate(), OWNER_EMAIL)
        testSetupHelper.updateBrandCustomer(deleted.token) { it.copy(deleted = true) }

        assertThat(loader.loadBrandsWhoUploadedRetailerAsAccount(retailer)).containsExactly(brand)
    }

    @Test
    fun `a guest email does not qualify the retailer and a late owner token refreshes the miss`() {
        val retailer = testSetupHelper.createRetailer()
        testSetupHelper.updateRetailer(retailer.token) { it.copy(emailAddress = EmailAddress(GUEST_EMAIL)) }
        testSetupHelper.createBrandCustomer(Token.generate(), GUEST_EMAIL)
        val owner = testSetupHelper.createUser(retailer.token, emailAddress = OWNER_EMAIL)
        val brand = Token.generate<BRAND>()
        testSetupHelper.createBrandCustomer(brand, OWNER_EMAIL, retailerToken = retailer.token)
        assertThat(brandMinimums.getCachedAccountBrands(retailer.token)).isEmpty()

        testSetupHelper.updateRetailer(retailer.token) { it.copy(ownerTokens = listOf(owner.token)) }

        assertThat(brandMinimums.getCachedAccountBrands(retailer.token)).containsExactly(brand.id)

        testSetupHelper.updateRetailer(retailer.token) { it.copy(ownerTokens = listOf()) }
        assertThat(brandMinimums.getCachedAccountBrands(retailer.token)).isEmpty()
    }

    private fun createRetailerWithOwner(email: String): Token<RETAILER> {
        val owner = Token.generate<USER>()
        val retailer = testSetupHelper.createRetailer(ownerTokens = listOf(owner))
        testSetupHelper.createUser(retailer.token, owner, emailAddress = email)
        return retailer.token
    }
}
