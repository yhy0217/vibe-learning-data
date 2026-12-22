package com.faire.carts.producers

import com.faire.carts.CartSetting
import com.faire.carts.ValidatedGetCartRequest
import com.faire.carts.ValidatedGetCartRequestFixture
import com.faire.carts.filter_sections.cache.CartFilterSectionsCache
import com.faire.carts.filter_sections.producers.CachedFilterSectionsProducer.CachedFilterSectionsResult
import com.faire.carts.filter_sections.renderers.FilterSectionRenderer
import com.faire.carts.persistence.Cursor
import com.faire.carts.producers.PaginatedBrandCartsProducer.PaginatedBrandCartsData
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.EncodedCursor
import com.faire.core.cache.FakeCaffeineProviderModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.TestSessionDataProvider
import com.faire.core.time.TestClock
import com.faire.localization.NoopStringTranslatorModule
import com.faire.proto.data.FilterSection
import com.faire.scope.ActionLoggingMetadataModule
import com.faire.settings.BackendTestSettingsModule
import com.faire.settings.FakeSettingAssignmentRecorder
import com.faire.settings.SettingsMutator
import com.faire.test.DefaultFaireTestModule
import com.google.gson.Gson
import io.mockk.every
import io.mockk.mockk
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = false)
@TagProductArea(ProductArea.CART)
internal class CachingFilterSectionsProducerTest {
    private val onSaleRenderer = mockk<FilterSectionRenderer>()
    private val regularRenderer = mockk<FilterSectionRenderer>()

    @MiskTestModule
    private val module = object : KAbstractModule() {
        override fun configure() {
            install(DefaultFaireTestModule(installGsonTypeAdaptersModule = true))
            install(FakeCaffeineProviderModule())
            install(ActionLoggingMetadataModule)
            install(NoopStringTranslatorModule)
            install(BackendTestSettingsModule())
            bindSet<FilterSectionRenderer> {
                toInstance(onSaleRenderer)
                toInstance(regularRenderer)
            }
        }
    }

    @Inject
    private lateinit var cartFilterSectionsCache: CartFilterSectionsCache

    @Inject
    private lateinit var gson: Gson

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var cachingFilterSectionsProducer: CachingFilterSectionsProducer

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var sessionDataProvider: TestSessionDataProvider

    @Inject
    private lateinit var settingAssignmentRecorder: FakeSettingAssignmentRecorder

    private lateinit var validatedGetCartRequest: ValidatedGetCartRequest
    private lateinit var paginatedBrandCartsData: PaginatedBrandCartsData
    private lateinit var encodedCursor: String

    @BeforeEach
    fun setup() {
        // Set up mock filter renderers
        val cartOnSaleFilter = FilterSection(
            displayName = "On Sale",
            fieldName = FilterSection.FieldName.CART_ON_SALE,
        )
        val regularFilter = FilterSection(
            displayName = "Regular Filter",
            fieldName = FilterSection.FieldName.USER,
        )

        every { onSaleRenderer.buildFilterSection(any(), any()) } returns cartOnSaleFilter
        every { regularRenderer.buildFilterSection(any(), any()) } returns regularFilter

        val cursor = Cursor(
            token = Token.generate(),
            lastUpdatedByRetailerAt = clock.currentDateTime().minusDays(1),
            paginationId = "uuid",
        )
        encodedCursor = EncodedCursor.encode(
            gson = gson,
            cursor = cursor,
        ).value
        validatedGetCartRequest = ValidatedGetCartRequestFixture.create(
            maxResults = 1,
            cursor = encodedCursor,
        )
        validatedGetCartRequest = ValidatedGetCartRequestFixture.create(maxResults = 1)
        paginatedBrandCartsData = PaginatedBrandCartsData(
            brandCarts = listOf(),
            nextCursor = encodedCursor,
            brandTokensWithActiveRemovals = setOf(),
        )

        // Default: experiment disabled (tests that care about the experiment will override)
        settingsMutator.writeSingleValue(CartSetting.ENABLE_CART_FILTER_IMPROVEMENTS_260202, false)
    }

    @Test
    fun `produces returns cached filter sections when shouldComputeAggregations is false`() {
        val cachedFilterSection = FilterSection(displayName = "Cached Filter")

        val cachedResult = CachedFilterSectionsResult(
            filterSections = listOf(cachedFilterSection),
            shouldComputeAggregations = false,
        )

        val result = cachingFilterSectionsProducer.produces(
            validatedGetCartRequest = validatedGetCartRequest,
            cachedResult = cachedResult,
            aggregationResults = mapOf(),
            paginatedBrandCartsData = paginatedBrandCartsData,
            sessionData = sessionDataProvider.setRetailerUser(),
            isOnSaleCartPrioritizationEnabled = false,
        )

        assertThat(result).containsExactly(cachedFilterSection)
    }

    @Test
    fun `produces computes filter sections when shouldComputeAggregations is true but does not cache on no cursor`() {
        val computedFilterSection = FilterSection(displayName = "Computed Filter")

        val cachedResult = CachedFilterSectionsResult(
            filterSections = listOf(),
            shouldComputeAggregations = true,
        )

        every {
            regularRenderer.buildFilterSection(
                filterKeys = any(),
                aggregationResults = mapOf(),
            )
        } returns computedFilterSection

        val paginatedDataWithoutCursor = PaginatedBrandCartsData(
            brandCarts = listOf(),
            nextCursor = null,
            brandTokensWithActiveRemovals = setOf(),
        )

        val result = cachingFilterSectionsProducer.produces(
            validatedGetCartRequest = validatedGetCartRequest,
            cachedResult = cachedResult,
            aggregationResults = mapOf(),
            paginatedBrandCartsData = paginatedDataWithoutCursor,
            sessionData = sessionDataProvider.setRetailerUser(),
            isOnSaleCartPrioritizationEnabled = false,
        )

        assertThat(result).containsExactly(computedFilterSection)
    }

    @Test
    fun `produces returns empty list when retrieval params is not PaginatedFilteredBrandCartRetrievalParams`() {
        val cachedFilterSection = FilterSection(displayName = "Cached Filter")
        val brandTokensRequest = ValidatedGetCartRequestFixture.create(
            brandTokens = listOf(Token.generate<BRAND>().id),
        )

        val cachedResult = CachedFilterSectionsResult(
            filterSections = listOf(cachedFilterSection),
            shouldComputeAggregations = false,
        )

        val result = cachingFilterSectionsProducer.produces(
            validatedGetCartRequest = brandTokensRequest,
            cachedResult = cachedResult,
            aggregationResults = mapOf(),
            paginatedBrandCartsData = paginatedBrandCartsData,
            sessionData = sessionDataProvider.setRetailerUser(),
            isOnSaleCartPrioritizationEnabled = false,
        )

        assertThat(result).isEmpty()
    }

    @Test
    fun `produces filters out null filter sections`() {
        val cachedResult = CachedFilterSectionsResult(
            filterSections = listOf(),
            shouldComputeAggregations = true,
        )

        every {
            regularRenderer.buildFilterSection(
                filterKeys = any(),
                aggregationResults = mapOf(),
            )
        } returns null

        val result = cachingFilterSectionsProducer.produces(
            validatedGetCartRequest = validatedGetCartRequest,
            cachedResult = cachedResult,
            aggregationResults = mapOf(),
            paginatedBrandCartsData = paginatedBrandCartsData,
            sessionData = sessionDataProvider.setRetailerUser(),
            isOnSaleCartPrioritizationEnabled = false,
        )

        assertThat(result).isEmpty()
    }

    @Test
    fun `produces does not cache when cursor is null`() {
        val computedFilterSection = FilterSection(displayName = "Computed Filter")

        val cachedResult = CachedFilterSectionsResult(
            filterSections = listOf(),
            shouldComputeAggregations = true,
        )

        val paginatedDataNoCursor = PaginatedBrandCartsData(
            brandCarts = listOf(),
            nextCursor = null,
            brandTokensWithActiveRemovals = setOf(),
        )

        every {
            regularRenderer.buildFilterSection(
                filterKeys = any(),
                aggregationResults = mapOf(),
            )
        } returns computedFilterSection

        val result = cachingFilterSectionsProducer.produces(
            validatedGetCartRequest = validatedGetCartRequest,
            cachedResult = cachedResult,
            aggregationResults = mapOf(),
            paginatedBrandCartsData = paginatedDataNoCursor,
            sessionData = sessionDataProvider.setRetailerUser(),
            isOnSaleCartPrioritizationEnabled = false,
        )

        assertThat(result).containsExactly(computedFilterSection)
        assertThat(cartFilterSectionsCache.get(validatedGetCartRequest.cartToken, encodedCursor)).isNull()
    }

    @Test
    fun `will cache filter sections`() {
        val computedFilterSection = FilterSection(displayName = "Computed Filter")

        val cachedResult = CachedFilterSectionsResult(
            filterSections = listOf(),
            shouldComputeAggregations = true,
        )

        every {
            regularRenderer.buildFilterSection(
                filterKeys = any(),
                aggregationResults = mapOf(),
            )
        } returns computedFilterSection

        val result = cachingFilterSectionsProducer.produces(
            validatedGetCartRequest = validatedGetCartRequest,
            cachedResult = cachedResult,
            aggregationResults = mapOf(),
            paginatedBrandCartsData = paginatedBrandCartsData,
            sessionData = sessionDataProvider.setRetailerUser(),
            isOnSaleCartPrioritizationEnabled = false,
        )

        assertThat(result).containsExactly(computedFilterSection)
        assertThat(cartFilterSectionsCache.get(validatedGetCartRequest.cartToken, encodedCursor)).isNotNull()
    }

    @Test
    fun `new filters are returned when experiment is enabled`() {
        settingsMutator.writeSingleValue(CartSetting.ENABLE_CART_FILTER_IMPROVEMENTS_260202, true)

        val cachedResult = CachedFilterSectionsResult(
            filterSections = listOf(),
            shouldComputeAggregations = true,
        )

        val result = cachingFilterSectionsProducer.produces(
            validatedGetCartRequest = validatedGetCartRequest,
            cachedResult = cachedResult,
            aggregationResults = mapOf(),
            paginatedBrandCartsData = paginatedBrandCartsData,
            sessionData = sessionDataProvider.setRetailerUser(),
            isOnSaleCartPrioritizationEnabled = false,
        )

        assertThat(result.map { it.fieldName }).containsExactlyInAnyOrder(
            FilterSection.FieldName.CART_ON_SALE,
            FilterSection.FieldName.USER,
        )
    }

    @Test
    fun `new filters are not returned when experiment is disabled`() {
        val cachedResult = CachedFilterSectionsResult(
            filterSections = listOf(),
            shouldComputeAggregations = true,
        )

        val result = cachingFilterSectionsProducer.produces(
            validatedGetCartRequest = validatedGetCartRequest,
            cachedResult = cachedResult,
            aggregationResults = mapOf(),
            paginatedBrandCartsData = paginatedBrandCartsData,
            sessionData = sessionDataProvider.setRetailerUser(),
            isOnSaleCartPrioritizationEnabled = false,
        )

        assertThat(result.map { it.fieldName }).containsExactly(FilterSection.FieldName.USER)
        assertThat(result.map { it.fieldName }).doesNotContain(
            FilterSection.FieldName.CART_ON_SALE,
        )
    }

    @Test
    fun `assignment is recorded when new filters are present and not recorded when absent`() {
        settingsMutator.writeConfiguration(CartSetting.ENABLE_CART_FILTER_IMPROVEMENTS_260202) {
            abTest(controlValue = false, treatmentValue = true) { traffic = ONE_HUNDRED_PERCENT }
        }

        val sessionData = sessionDataProvider.setRetailerUser()
        val cachedResult = CachedFilterSectionsResult(
            filterSections = listOf(),
            shouldComputeAggregations = true,
        )

        cachingFilterSectionsProducer.produces(
            validatedGetCartRequest = validatedGetCartRequest,
            cachedResult = cachedResult,
            aggregationResults = mapOf(),
            paginatedBrandCartsData = paginatedBrandCartsData,
            sessionData = sessionData,
            isOnSaleCartPrioritizationEnabled = false,
        )

        settingAssignmentRecorder.assertAssignments(
            CartSetting.ENABLE_CART_FILTER_IMPROVEMENTS_260202,
            RetailerSessionData.fromSessionData(sessionData)!!,
        )

        settingAssignmentRecorder.reset()

        val userFilter = FilterSection(
            displayName = "User Filter",
            fieldName = FilterSection.FieldName.USER,
        )
        every { onSaleRenderer.buildFilterSection(any(), any()) } returns null
        every { regularRenderer.buildFilterSection(any(), any()) } returns userFilter

        cachingFilterSectionsProducer.produces(
            validatedGetCartRequest = validatedGetCartRequest,
            cachedResult = cachedResult,
            aggregationResults = mapOf(),
            paginatedBrandCartsData = paginatedBrandCartsData,
            sessionData = sessionData,
            isOnSaleCartPrioritizationEnabled = false,
        )

        settingAssignmentRecorder.assertNotBucketed(
            setting = CartSetting.ENABLE_CART_FILTER_IMPROVEMENTS_260202,
            experimentIdentifier = sessionData.retailerToken!!.id,
        )
    }

    @Test
    fun `on-sale filter is returned when on-sale cart prioritization is enabled without cart filter improvements`() {
        val cachedResult = CachedFilterSectionsResult(
            filterSections = listOf(),
            shouldComputeAggregations = true,
        )

        val result = cachingFilterSectionsProducer.produces(
            validatedGetCartRequest = validatedGetCartRequest,
            cachedResult = cachedResult,
            aggregationResults = mapOf(),
            paginatedBrandCartsData = paginatedBrandCartsData,
            sessionData = sessionDataProvider.setRetailerUser(),
            isOnSaleCartPrioritizationEnabled = true,
        )

        assertThat(result.map { it.fieldName }).containsExactlyInAnyOrder(
            FilterSection.FieldName.CART_ON_SALE,
            FilterSection.FieldName.USER,
        )
        assertThat(
            cartFilterSectionsCache.get(
                cartToken = validatedGetCartRequest.cartToken,
                cursor = encodedCursor,
                isOnSaleCartPrioritizationEnabled = true,
            ),
        ).isNotNull()
        assertThat(
            cartFilterSectionsCache.get(
                cartToken = validatedGetCartRequest.cartToken,
                cursor = encodedCursor,
                isOnSaleCartPrioritizationEnabled = false,
            ),
        ).isNull()
    }

    @Test
    fun `on-sale cart prioritization admits CART_ON_SALE without recording cart filter improvements assignment`() {
        settingsMutator.writeConfiguration(CartSetting.ENABLE_CART_FILTER_IMPROVEMENTS_260202) {
            abTest(controlValue = false, treatmentValue = true) { traffic = ONE_HUNDRED_PERCENT }
        }

        val sessionData = sessionDataProvider.setRetailerUser()
        val cachedResult = CachedFilterSectionsResult(
            filterSections = listOf(),
            shouldComputeAggregations = true,
        )

        val result = cachingFilterSectionsProducer.produces(
            validatedGetCartRequest = validatedGetCartRequest,
            cachedResult = cachedResult,
            aggregationResults = mapOf(),
            paginatedBrandCartsData = paginatedBrandCartsData,
            sessionData = sessionData,
            isOnSaleCartPrioritizationEnabled = true,
        )

        assertThat(result.map { it.fieldName }).containsExactlyInAnyOrder(
            FilterSection.FieldName.CART_ON_SALE,
            FilterSection.FieldName.USER,
        )
        settingAssignmentRecorder.assertNotBucketed(
            setting = CartSetting.ENABLE_CART_FILTER_IMPROVEMENTS_260202,
            experimentIdentifier = sessionData.retailerToken!!.id,
        )
    }
}
