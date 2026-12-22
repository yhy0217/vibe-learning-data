package com.faire.retailers.off_faire_match

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea.RETAILER_OFF_FAIRE_MATCH
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.retailers.off_faire_match.RetailerOffFaireMatchTestHelper
import com.faire.layout.users.RetailerUserTester
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(RETAILER_OFF_FAIRE_MATCH)
@MiskTest(startService = true)
internal class LayoutRetailerOffFaireMatchManagerTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var retailerOffFaireMatchManager: RetailerOffFaireMatchManager

    @Inject
    private lateinit var retailerOffFaireMatchTestHelper: RetailerOffFaireMatchTestHelper

    private lateinit var retailer: RetailerUserTester
    private lateinit var retailerToken: Token<RETAILER>

    @BeforeEach
    fun setUp() {
        retailerOffFaireMatchTestHelper.setUpOffFaireProductMatchingRelatedDynamoTables()
    }

    @Test
    fun `getVectorSearchMatchedFaireProducts returns matched products for a non-blocked domain`() {
        val websiteUrl = "https://www.vector-match-test.com"
        retailer = retailerUserTesterFactory.create(websiteUrl = websiteUrl)
        retailerToken = retailer.token

        val expectedProductTokens = retailerOffFaireMatchTestHelper
            .loadAndGetSimulatedVectorMatchedFaireProductTokens(websiteUrl = websiteUrl)

        val result = retailerOffFaireMatchManager.getVectorSearchMatchedFaireProducts(retailerToken)

        assertThat(result).containsExactlyInAnyOrderElementsOf(expectedProductTokens)
    }

    @Test
    fun `getVectorSearchMatchedFaireProducts returns empty when the retailer website is a blocked domain`() {
        val blockedWebsiteUrl = "https://www.amazon.com"
        retailer = retailerUserTesterFactory.create(websiteUrl = blockedWebsiteUrl)
        retailerToken = retailer.token

        retailerOffFaireMatchTestHelper.blacklistRootDomainLabel("amazon")

        // Seed vector-search matches for the blocked domain host; they must not be returned.
        retailerOffFaireMatchTestHelper.loadAndGetSimulatedVectorMatchedFaireProductTokens(websiteUrl = blockedWebsiteUrl)

        val result = retailerOffFaireMatchManager.getVectorSearchMatchedFaireProducts(retailerToken)

        assertThat(result).isEmpty()
    }

    @Test
    fun `getVectorSearchMatchedFaireProducts returns matched products when the retailer website has no scheme`() {
        retailer = retailerUserTesterFactory.create(websiteUrl = "www.vector-match-test.com")
        retailerToken = retailer.token

        val expectedProductTokens = retailerOffFaireMatchTestHelper
            .loadAndGetSimulatedVectorMatchedFaireProductTokens(websiteUrl = "https://www.vector-match-test.com")

        val result = retailerOffFaireMatchManager.getVectorSearchMatchedFaireProducts(retailerToken)

        assertThat(result).containsExactlyInAnyOrderElementsOf(expectedProductTokens)
    }

    @Test
    fun `getVectorSearchMatchedFaireProducts ignores a retailer website that is a placeholder`() {
        retailer = retailerUserTesterFactory.create(websiteUrl = "N/A")
        retailerToken = retailer.token
        retailerOffFaireMatchTestHelper.loadAndGetSimulatedVectorMatchedFaireProductTokens(websiteUrl = "http://n/A")

        val result = retailerOffFaireMatchManager.getVectorSearchMatchedFaireProducts(retailerToken)

        assertThat(result).isEmpty()
    }

    @Test
    fun `getVectorSearchMatchedFaireProducts ignores a retailer website that is an email address`() {
        retailer = retailerUserTesterFactory.create(websiteUrl = "person@other-shop.com")
        retailerToken = retailer.token
        retailerOffFaireMatchTestHelper
            .loadAndGetSimulatedVectorMatchedFaireProductTokens(websiteUrl = "https://other-shop.com")

        val result = retailerOffFaireMatchManager.getVectorSearchMatchedFaireProducts(retailerToken)

        assertThat(result).isEmpty()
    }
}
