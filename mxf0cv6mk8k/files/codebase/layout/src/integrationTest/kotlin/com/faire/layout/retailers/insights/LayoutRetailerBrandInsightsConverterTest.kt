package com.faire.layout.retailers.insights

import com.faire.address.Country
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.RETAILER_BRAND_INSIGHT
import com.faire.common.mapToSet
import com.faire.core.inject.seedMapEntry
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionData
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.core.session.TestSessionDataProvider
import com.faire.core.time.Clock
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.proto.data.BasicUser
import com.faire.proto.data.FreeShippingInformation
import com.faire.proto.data.Image
import com.faire.proto.data.Membership
import com.faire.proto.retailer.RetailerBrandInsight.InsightType
import com.faire.proto.retailer.RetailerBrandUpdatesResponse.BrandUpdateInformation
import com.faire.retailers.insider.MembershipEligibility
import com.faire.retailers.insights.BrandUpdateBrandData
import com.faire.retailers.insights.BrandUpdateInsightData
import com.faire.retailers.insights.LayoutRetailerBrandInsightsConverter
import com.faire.retailers.insights.RetailerBrandInsightContent.NewProductsContent
import com.faire.retailers.insights.RetailerBrandInsightContent.NewToFaireSourceContent
import com.faire.settings.FulfilledByFaireSetting.FULFILLED_BY_FAIRE_RETAILER_EXPERIENCE_250710
import com.faire.settings.SettingsMutator
import com.google.gson.Gson
import jakarta.inject.Inject
import misk.Action
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.Optional

@MiskTest(startService = true)
@TagProductArea(ProductArea.INSIGHTS_UPDATES_HUB)
internal class LayoutRetailerBrandInsightsConverterTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var converter: LayoutRetailerBrandInsightsConverter

    @Inject
    private lateinit var clock: Clock

    @Inject
    private lateinit var gson: Gson

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    @Inject
    private lateinit var sessionDataProvider: TestSessionDataProvider

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    private lateinit var retailerToken: Token<RETAILER>
    private lateinit var sessionData: SessionData

    @BeforeEach
    fun setup() {
        val retailer = testSetupHelper.createRetailer()
        retailerToken = retailer.token
        sessionData = sessionDataProvider.set(
            BasicUser(token = Token.generate<TokenType.USER>().id),
            retailerToken = retailerToken,
        )
    }

    @Test
    fun `convertInsightToBrandUpdatesInformation converts NEW_PRODUCTS insight with products`() {
        val brand = testSetupHelper.createBrand()
        val product1 = testSetupHelper.createProductForBrand(brandToken = brand.token)
        val product2 = testSetupHelper.createProductForBrand(brandToken = brand.token)

        val productTokens = setOf(
            product1.token,
            product2.token,
        )
        val content = gson.toJson(NewProductsContent(productTokens = productTokens))

        val insightData = createBrandUpdateInsightData(
            brandToken = brand.token,
            brandName = brand.name,
            type = InsightType.NEW_PRODUCTS,
            content = content,
        )

        val result = actionScopedRequestInformationProvider.withRequestInformationOverride(
            enterActionScope = true,
            otherSeedMapData = mapOf(
                seedMapEntry(Optional.empty<Action>()),
                seedMapEntry(Optional.of(sessionData)),
            ),
        ) {
            converter.convertInsightToBrandUpdatesInformation(
                brandUpdateInsightData = listOf(insightData),
                retailerToken = retailerToken,
                requestId = "test-request",
            )
        }

        assertThat(result).hasSize(1)
        assertThat(result[0].brandToken).isEqualTo(brand.token.id)
        assertThat(result[0].insightTypeString).isEqualTo(InsightType.NEW_PRODUCTS.name)
        assertThat(result[0].productTiles).isNotEmpty()
    }

    @Test
    fun `convertInsightToBrandUpdatesInformation skips insights with no eligible products`() {
        val brand = testSetupHelper.createBrand()
        val nonExistentProductToken = Token.generate<PRODUCT>()

        val content = gson.toJson(NewProductsContent(productTokens = setOf(nonExistentProductToken)))

        val insightData = createBrandUpdateInsightData(
            brandToken = brand.token,
            brandName = brand.name,
            type = InsightType.NEW_PRODUCTS,
            content = content,
        )

        val result = actionScopedRequestInformationProvider.withRequestInformationOverride(
            enterActionScope = true,
            otherSeedMapData = mapOf(
                seedMapEntry(Optional.empty<Action>()),
                seedMapEntry(Optional.of(sessionData)),
            ),
        ) {
            converter.convertInsightToBrandUpdatesInformation(
                brandUpdateInsightData = listOf(insightData),
                retailerToken = retailerToken,
                requestId = "test-request",
            )
        }

        assertThat(result).isEmpty()
    }

    @Test
    fun `convertInsightToBrandUpdatesInformation preserves insight metadata`() {
        val brand = testSetupHelper.createBrand()
        val product = testSetupHelper.createProductForBrand(brandToken = brand.token)

        val productTokens = setOf(product.token)
        val content = gson.toJson(NewProductsContent(productTokens = productTokens))
        val insightToken = Token.generate<RETAILER_BRAND_INSIGHT>()

        val insightData = createBrandUpdateInsightData(
            brandToken = brand.token,
            brandName = brand.name,
            type = InsightType.NEW_PRODUCTS,
            content = content,
            insightTokens = listOf(insightToken),
            isFirstSeenInsight = true,
            isInsightSeen = false,
        )

        val result = actionScopedRequestInformationProvider.withRequestInformationOverride(
            enterActionScope = true,
            otherSeedMapData = mapOf(
                seedMapEntry(Optional.empty<Action>()),
                seedMapEntry(Optional.of(sessionData)),
            ),
        ) {
            converter.convertInsightToBrandUpdatesInformation(
                brandUpdateInsightData = listOf(insightData),
                retailerToken = retailerToken,
                requestId = "test-request",
            )
        }

        assertThat(result).hasSize(1)
        assertThat(result[0].insightTokens).containsExactly(insightToken.id)
        assertThat(result[0].isFirstSeenInsight).isTrue()
        assertThat(result[0].isInsightSeen).isFalse()
    }

    @Test
    fun `convertInsightToBrandUpdatesInformation converts multiple insights for different brands`() {
        val brand1 = testSetupHelper.createBrand()
        val brand2 = testSetupHelper.createBrand()
        val product1 = testSetupHelper.createProductForBrand(brandToken = brand1.token)
        val product2 = testSetupHelper.createProductForBrand(brandToken = brand2.token)

        val content1 = gson.toJson(NewProductsContent(productTokens = setOf(product1.token)))
        val content2 = gson.toJson(NewProductsContent(productTokens = setOf(product2.token)))

        val insights = listOf(
            createBrandUpdateInsightData(
                brandToken = brand1.token,
                brandName = brand1.name,
                type = InsightType.NEW_PRODUCTS,
                content = content1,
            ),
            createBrandUpdateInsightData(
                brandToken = brand2.token,
                brandName = brand2.name,
                type = InsightType.NEW_PRODUCTS,
                content = content2,
            ),
        )

        val result = actionScopedRequestInformationProvider.withRequestInformationOverride(
            enterActionScope = true,
            otherSeedMapData = mapOf(
                seedMapEntry(Optional.empty<Action>()),
                seedMapEntry(Optional.of(sessionData)),
            ),
        ) {
            converter.convertInsightToBrandUpdatesInformation(
                brandUpdateInsightData = insights,
                retailerToken = retailerToken,
                requestId = "test-request",
            )
        }

        assertThat(result).hasSize(2)
        assertThat(result.map { it.brandToken }).containsExactlyInAnyOrder(brand1.token.id, brand2.token.id)
    }

    @Test
    fun `convertInsightToBrandUpdatesInformation converts NEW_TO_FAIRE_SOURCE insight with brand products`() {
        val brand = testSetupHelper.createBrand(initialProductCount = 0)
        val productToken1 = testSetupHelper.createProductForBrand(brandToken = brand.token).token.id
        val productToken2 = testSetupHelper.createProductForBrand(brandToken = brand.token).token.id

        val content = gson.toJson(NewToFaireSourceContent(brandToken = brand.token))

        val insightData = createBrandUpdateInsightData(
            brandToken = brand.token,
            brandName = brand.name,
            type = InsightType.NEW_TO_FAIRE_SOURCE,
            content = content,
        )

        val result = actionScopedRequestInformationProvider.withRequestInformationOverride(
            enterActionScope = true,
            otherSeedMapData = mapOf(
                seedMapEntry(Optional.empty<Action>()),
                seedMapEntry(Optional.of(sessionData)),
            ),
        ) {
            converter.convertInsightToBrandUpdatesInformation(
                brandUpdateInsightData = listOf(insightData),
                retailerToken = retailerToken,
                requestId = "test-request",
            )
        }

        with(result.single()) {
            assertThat(brandToken).isEqualTo(brand.token.id)
            assertThat(insightTypeString).isEqualTo(InsightType.NEW_TO_FAIRE_SOURCE.name)
            assertThat(productTiles.map { it.product!!.token }).containsExactlyInAnyOrder(productToken1, productToken2)
        }
    }

    @Test
    fun `convertInsightToBrandUpdatesInformation filters out NEW_TO_FAIRE_SOURCE when the retailer is not Faire Source eligible`() {
        settingsMutator.writeSingleValue(FULFILLED_BY_FAIRE_RETAILER_EXPERIENCE_250710, false)
        val brand = testSetupHelper.createBrand(initialProductCount = 2)

        val content = gson.toJson(NewToFaireSourceContent(brandToken = brand.token))

        val insightData = createBrandUpdateInsightData(
            brandToken = brand.token,
            brandName = brand.name,
            type = InsightType.NEW_TO_FAIRE_SOURCE,
            content = content,
        )

        val result = actionScopedRequestInformationProvider.withRequestInformationOverride(
            enterActionScope = true,
            otherSeedMapData = mapOf(
                seedMapEntry(Optional.empty<Action>()),
                seedMapEntry(Optional.of(sessionData)),
            ),
        ) {
            converter.convertInsightToBrandUpdatesInformation(
                brandUpdateInsightData = listOf(insightData),
                retailerToken = retailerToken,
                requestId = "test-request",
            )
        }

        assertThat(result).isEmpty()
    }

    @Test
    fun `convertInsightToBrandUpdatesInformation filters out NEW_TO_FAIRE_SOURCE for non-Faire-Source retailer`() {
        settingsMutator.writeSingleValue(FULFILLED_BY_FAIRE_RETAILER_EXPERIENCE_250710, false)

        val brand = testSetupHelper.createBrand(initialProductCount = 2)

        val content = gson.toJson(NewToFaireSourceContent(brandToken = brand.token))

        val insightData = createBrandUpdateInsightData(
            brandToken = brand.token,
            brandName = brand.name,
            type = InsightType.NEW_TO_FAIRE_SOURCE,
            content = content,
        )

        val result = actionScopedRequestInformationProvider.withRequestInformationOverride(
            enterActionScope = true,
            otherSeedMapData = mapOf(
                seedMapEntry(Optional.empty<Action>()),
                seedMapEntry(Optional.of(sessionData)),
            ),
        ) {
            converter.convertInsightToBrandUpdatesInformation(
                brandUpdateInsightData = listOf(insightData),
                retailerToken = retailerToken,
                requestId = "test-request",
            )
        }

        assertThat(result).isEmpty()
    }

    @Test
    fun `getBrandInsightsForRecommendation returns enriched product tiles for NEW_PRODUCTS insight`() {
        val brand = testSetupHelper.createBrand()
        val product1 = testSetupHelper.createProductForBrand(brandToken = brand.token, name = "Product One")
        val product2 = testSetupHelper.createProductForBrand(brandToken = brand.token, name = "Product Two")

        val content = gson.toJson(NewProductsContent(productTokens = setOf(product1.token, product2.token)))

        val insightData = createBrandUpdateInsightData(
            brandToken = brand.token,
            brandName = brand.name,
            type = InsightType.NEW_PRODUCTS,
            content = content,
        )

        val result = actionScopedRequestInformationProvider.withRequestInformationOverride(
            enterActionScope = true,
            otherSeedMapData = mapOf(
                seedMapEntry(Optional.empty<Action>()),
                seedMapEntry(Optional.of(sessionData)),
            ),
        ) {
            converter.getBrandInsightsForRecommendation(
                brandUpdateInsightData = listOf(insightData),
                retailerToken = retailerToken,
                requestId = "test-request",
            )
        }

        assertThat(result).hasSize(1)
        assertThat(result[0].brandToken).isEqualTo(brand.token.id)
        assertThat(result[0].insightTypeString).isEqualTo(InsightType.NEW_PRODUCTS.name)
        assertThat(result[0].productTiles.map { it.product?.token }).containsExactlyInAnyOrder(product1.token.id, product2.token.id)
        assertThat(result[0].productTiles.map { it.product?.name }).containsExactlyInAnyOrder("Product One", "Product Two")
    }

    @Test
    fun `getBrandInsightsForRecommendation skips insights with no eligible products`() {
        val brand = testSetupHelper.createBrand()
        val nonExistentProductToken = Token.generate<PRODUCT>()

        val content = gson.toJson(NewProductsContent(productTokens = setOf(nonExistentProductToken)))

        val insightData = createBrandUpdateInsightData(
            brandToken = brand.token,
            brandName = brand.name,
            type = InsightType.NEW_PRODUCTS,
            content = content,
        )

        val result = actionScopedRequestInformationProvider.withRequestInformationOverride(
            enterActionScope = true,
            otherSeedMapData = mapOf(
                seedMapEntry(Optional.empty<Action>()),
                seedMapEntry(Optional.of(sessionData)),
            ),
        ) {
            converter.getBrandInsightsForRecommendation(
                brandUpdateInsightData = listOf(insightData),
                retailerToken = retailerToken,
                requestId = "test-request",
            )
        }

        assertThat(result).isEmpty()
    }

    @Test
    fun `getBrandInsightsForRecommendation preserves insight metadata`() {
        val brand = testSetupHelper.createBrand()
        val product = testSetupHelper.createProductForBrand(brandToken = brand.token)
        val insightToken = Token.generate<RETAILER_BRAND_INSIGHT>()

        val content = gson.toJson(NewProductsContent(productTokens = setOf(product.token)))

        val insightData = createBrandUpdateInsightData(
            brandToken = brand.token,
            brandName = brand.name,
            type = InsightType.NEW_PRODUCTS,
            content = content,
            insightTokens = listOf(insightToken),
            isFirstSeenInsight = true,
            isInsightSeen = false,
        )

        val result = actionScopedRequestInformationProvider.withRequestInformationOverride(
            enterActionScope = true,
            otherSeedMapData = mapOf(
                seedMapEntry(Optional.empty<Action>()),
                seedMapEntry(Optional.of(sessionData)),
            ),
        ) {
            converter.getBrandInsightsForRecommendation(
                brandUpdateInsightData = listOf(insightData),
                retailerToken = retailerToken,
                requestId = "test-request",
            )
        }

        assertThat(result).hasSize(1)
        assertThat(result[0].insightTokens).containsExactly(insightToken.id)
        assertThat(result[0].isFirstSeenInsight).isTrue()
        assertThat(result[0].isInsightSeen).isFalse()
    }

    @Test
    fun `getBrandInsightsForRecommendation populates insiderLabel for a brand with insider benefits`() {
        // firstActiveAt is older than INSIDER_EXCLUSIVITY_DURATION (2 days) so the brand is not
        // treated as insider-exclusive and does not get a NEW_ARRIVALS_FREE_SHIPPING faire-funded
        // promo, which would otherwise outrank Insider free shipping under dedup and suppress the
        // insider label.
        val brand = testSetupHelper.createBrand(
            basedInCountry = Country.USA,
            firstActiveAt = clock.currentDateTime().minusDays(30),
        )
        val product = testSetupHelper.createProductForBrand(brandToken = brand.token)
        testSetupHelper.addInsiderBenefitsForRetailer(
            retailerToken,
            brand.token,
            FreeShippingInformation.FreeShippingReason.INSIDER_MEMBERSHIP3_BY_RELATIONSHIP,
        )
        testSetupHelper.updateRetailer(retailerToken) { event ->
            event.copy(
                membershipEligibility = MembershipEligibility.NAM_V3_1999.name,
                latestMembership = TestSetupHelper.SIMPLE_MEMBERSHIP.copy(
                    active = true,
                    state = Membership.State.ACTIVE,
                ),
            )
        }

        val content = gson.toJson(NewProductsContent(productTokens = setOf(product.token)))
        val insightData = createBrandUpdateInsightData(
            brandToken = brand.token,
            brandName = brand.name,
            type = InsightType.NEW_PRODUCTS,
            content = content,
        )

        val result = actionScopedRequestInformationProvider.withRequestInformationOverride(
            enterActionScope = true,
            otherSeedMapData = mapOf(
                seedMapEntry(Optional.empty<Action>()),
                seedMapEntry(Optional.of(sessionData)),
            ),
        ) {
            converter.getBrandInsightsForRecommendation(
                brandUpdateInsightData = listOf(insightData),
                retailerToken = retailerToken,
                requestId = "test-request",
            )
        }

        assertThat(result).hasSize(1)
        assertThat(result[0].cardInformation.insiderLabel).isNotNull()
    }

    @Test
    fun `getBrandInsightsForRecommendation filters out NEW_TO_FAIRE_SOURCE when the retailer is not Faire Source eligible`() {
        settingsMutator.writeSingleValue(FULFILLED_BY_FAIRE_RETAILER_EXPERIENCE_250710, false)
        val brand = testSetupHelper.createBrand(initialProductCount = 2)

        val content = gson.toJson(NewToFaireSourceContent(brandToken = brand.token))

        val insightData = createBrandUpdateInsightData(
            brandToken = brand.token,
            brandName = brand.name,
            type = InsightType.NEW_TO_FAIRE_SOURCE,
            content = content,
        )

        val result = actionScopedRequestInformationProvider.withRequestInformationOverride(
            enterActionScope = true,
            otherSeedMapData = mapOf(
                seedMapEntry(Optional.empty<Action>()),
                seedMapEntry(Optional.of(sessionData)),
            ),
        ) {
            converter.getBrandInsightsForRecommendation(
                brandUpdateInsightData = listOf(insightData),
                retailerToken = retailerToken,
                requestId = "test-request",
            )
        }

        assertThat(result).isEmpty()
    }

    @Test
    fun `convertInsightToBrandUpdatesInformation caps product tiles at 4`() {
        val result = convertNewProductsInsightWithProductCount(productCount = 6)
        assertThat(result.single().productTiles).hasSize(4)
    }

    @Test
    fun `getBrandInsightsForRecommendation caps product tiles at 4`() {
        val result = getBrandInsightsForRecommendationWithProductCount(productCount = 6)
        assertThat(result.single().productTiles).hasSize(4)
    }

    private fun convertNewProductsInsightWithProductCount(
        productCount: Int,
    ): List<BrandUpdateInformation> {
        return withNewProductsInsight(productCount) { insightData ->
            converter.convertInsightToBrandUpdatesInformation(
                brandUpdateInsightData = listOf(insightData),
                retailerToken = retailerToken,
                requestId = "test-request",
            )
        }
    }

    private fun getBrandInsightsForRecommendationWithProductCount(
        productCount: Int,
    ): List<LayoutRetailerBrandInsightsConverter.BrandInsightRecommendationData> {
        return withNewProductsInsight(productCount) { insightData ->
            converter.getBrandInsightsForRecommendation(
                brandUpdateInsightData = listOf(insightData),
                retailerToken = retailerToken,
                requestId = "test-request",
            )
        }
    }

    private fun <T> withNewProductsInsight(
        productCount: Int,
        block: (BrandUpdateInsightData) -> T,
    ): T {
        val brand = testSetupHelper.createBrand()
        val productTokens = (1..productCount).mapToSet {
            testSetupHelper.createProductForBrand(brandToken = brand.token).token
        }
        val content = gson.toJson(NewProductsContent(productTokens = productTokens))
        val insightData = createBrandUpdateInsightData(
            brandToken = brand.token,
            brandName = brand.name,
            type = InsightType.NEW_PRODUCTS,
            content = content,
        )

        return actionScopedRequestInformationProvider.withRequestInformationOverride(
            enterActionScope = true,
            otherSeedMapData = mapOf(
                seedMapEntry(Optional.empty<Action>()),
                seedMapEntry(Optional.of(sessionData)),
            ),
        ) {
            block(insightData)
        }
    }

    private fun createBrandUpdateInsightData(
        brandToken: Token<BRAND>,
        brandName: String,
        type: InsightType,
        content: String,
        insightTokens: List<Token<RETAILER_BRAND_INSIGHT>> = listOf(Token.generate()),
        isFirstSeenInsight: Boolean = false,
        isInsightSeen: Boolean = false,
    ): BrandUpdateInsightData {
        return BrandUpdateInsightData(
            insightTokens = insightTokens,
            isFirstSeenInsight = isFirstSeenInsight,
            isInsightSeen = isInsightSeen,
            availableAt = clock.currentDateTime(),
            type = type,
            content = content,
            brandUpdateBrandData = BrandUpdateBrandData(
                brandName = brandName,
                brandToken = brandToken,
                brandProfileImage = Image(url = "https://example.com/image.jpg"),
                brandShipsFromCountry = Country.USA,
                brandBasedIn = Country.USA,
            ),
        )
    }
}
