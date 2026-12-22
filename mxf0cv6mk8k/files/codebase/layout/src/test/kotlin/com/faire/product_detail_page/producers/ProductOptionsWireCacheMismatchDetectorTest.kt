package com.faire.product_detail_page.producers

import com.faire.catalogs.products.ProductOptionEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toDateTime
import com.faire.core.cache.FakeWireAdapter
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.persistence.DbProductOption
import com.faire.persistence.WriteSession
import com.faire.product_detail_page.producers.ProductOptionsWireCacheMismatchDetector.MismatchReason
import com.faire.product_detail_page.producers.ProductOptionsWireCacheTestFixtures.DEFAULT_VERSION
import com.faire.proto.data.LayoutProductOption
import com.faire.proto.data.Product
import com.faire.proto.data.ProductOption
import com.faire.proto.measurements.Measurements
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.MethodSource

private const val CREATED_AT_MILLIS = 1_760_000_000_000L
private const val EXPECTED_SHIP_DATE_MILLIS = 1_765_000_000_000L
private const val BACKORDERED_UNTIL_MILLIS = 1_766_000_000_000L
private const val STOP_SELLING_AT_MILLIS = 1_767_000_000_000L

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class ProductOptionsWireCacheMismatchDetectorTest {
    @Test
    fun `returns null when both option lists are empty`() {
        assertThat(ProductOptionsWireCacheMismatchDetector.findMismatch(listOf(), listOf())).isNull()
    }

    @Test
    fun `returns null when cached options match db options regardless of ordering`() {
        val optionTokenA = Token.generate<PRODUCT_OPTION>()
        val optionTokenB = Token.generate<PRODUCT_OPTION>()

        val result = ProductOptionsWireCacheMismatchDetector.findMismatch(
            cachedOptions = listOf(
                ProductOptionsWireCacheTestFixtures.layoutProductOption(optionTokenB.id),
                ProductOptionsWireCacheTestFixtures.layoutProductOption(
                    token = optionTokenA.id,
                    state = Product.State.SALES_PAUSED,
                ),
            ),
            dbOptions = listOf(
                ProductOptionsWireCacheTestFixtures.optionSnapshot(
                    token = optionTokenA,
                    state = Product.State.SALES_PAUSED,
                ),
                ProductOptionsWireCacheTestFixtures.optionSnapshot(optionTokenB),
            ),
        )

        assertThat(result).isNull()
    }

    @Test
    fun `returns OPTION_SET_DIFFERS when cached options are empty but db has options`() {
        val db = listOf(ProductOptionsWireCacheTestFixtures.optionSnapshot(Token.generate()))
        assertThat(ProductOptionsWireCacheMismatchDetector.findMismatch(listOf(), db))
            .isEqualTo(MismatchReason.OPTION_SET_DIFFERS)
    }

    @Test
    fun `returns OPTION_SET_DIFFERS when cached options include an option no longer in db`() {
        val keptToken = Token.generate<PRODUCT_OPTION>()
        val deletedToken = Token.generate<PRODUCT_OPTION>()
        val cached = listOf(
            ProductOptionsWireCacheTestFixtures.layoutProductOption(keptToken.id),
            ProductOptionsWireCacheTestFixtures.layoutProductOption(deletedToken.id),
        )
        val db = listOf(ProductOptionsWireCacheTestFixtures.optionSnapshot(keptToken))

        assertThat(ProductOptionsWireCacheMismatchDetector.findMismatch(cached, db))
            .isEqualTo(MismatchReason.OPTION_SET_DIFFERS)
    }

    @Test
    fun `returns OPTION_SET_DIFFERS when option counts match but tokens differ`() {
        val cached = listOf(ProductOptionsWireCacheTestFixtures.layoutProductOption(Token.generate<PRODUCT_OPTION>().id))
        val db = listOf(ProductOptionsWireCacheTestFixtures.optionSnapshot(Token.generate()))

        assertThat(ProductOptionsWireCacheMismatchDetector.findMismatch(cached, db))
            .isEqualTo(MismatchReason.OPTION_SET_DIFFERS)
    }

    @Test
    fun `returns OPTION_SET_DIFFERS when a cached option has a null token`() {
        val db = listOf(ProductOptionsWireCacheTestFixtures.optionSnapshot(Token.generate()))

        assertThat(
            ProductOptionsWireCacheMismatchDetector.findMismatch(
                cachedOptions = listOf(ProductOptionsWireCacheTestFixtures.layoutProductOption(null)),
                dbOptions = db,
            ),
        ).isEqualTo(MismatchReason.OPTION_SET_DIFFERS)
    }

    @Test
    fun `returns OPTION_SET_DIFFERS when cached options contain duplicate tokens`() {
        val optionTokenA = Token.generate<PRODUCT_OPTION>()
        val optionTokenB = Token.generate<PRODUCT_OPTION>()
        val cached = listOf(
            ProductOptionsWireCacheTestFixtures.layoutProductOption(optionTokenA.id),
            ProductOptionsWireCacheTestFixtures.layoutProductOption(optionTokenA.id),
        )
        val db = listOf(
            ProductOptionsWireCacheTestFixtures.optionSnapshot(optionTokenA),
            ProductOptionsWireCacheTestFixtures.optionSnapshot(optionTokenB),
        )

        assertThat(ProductOptionsWireCacheMismatchDetector.findMismatch(cached, db))
            .isEqualTo(MismatchReason.OPTION_SET_DIFFERS)
    }

    @Test
    fun `returns null when cached option version is newer than lagging replica`() {
        val optionToken = Token.generate<PRODUCT_OPTION>()
        val newerCachedOption = ProductOptionsWireCacheTestFixtures.layoutProductOption(
            token = optionToken.id,
            state = Product.State.FOR_SALE,
        ).copy(
            version = DEFAULT_VERSION + 1,
            expectedShipDate = null,
        )
        val laggingReplicaOption = ProductOptionsWireCacheTestFixtures.optionSnapshot(
            token = optionToken,
            state = Product.State.SALES_PAUSED,
        )

        val result = ProductOptionsWireCacheMismatchDetector.findMismatch(
            cachedOptions = listOf(newerCachedOption),
            dbOptions = listOf(laggingReplicaOption),
        )

        assertThat(result).isNull()
    }

    @Test
    fun `returns null when real DbProductOption with all compared fields populated round-trips through toWire`() {
        val event = productOptionEvent(
            orderabilityType = ProductOption.OrderabilityType.PREORDER,
            expectedShipDateMillis = EXPECTED_SHIP_DATE_MILLIS,
            expectedShipWindowDays = 5,
            soldInPrePacks = true,
            brandAvailability = Product.BrandAvailability.OUT_OF_STOCK,
            backorderedUntilDateMillis = BACKORDERED_UNTIL_MILLIS,
            stopSellingAtMillis = STOP_SELLING_AT_MILLIS,
        )
        val dbOption = DbProductOption().apply {
            initialize(mockk<WriteSession>(relaxed = true), event)
            sync(event)
            version = DEFAULT_VERSION
        }
        val wired = FakeWireAdapter.toWire(dbOption)

        with(dbOption) {
            assertThat(brandAvailability).isEqualTo(Product.BrandAvailability.OUT_OF_STOCK)
            assertThat(orderabilityType).isEqualTo(ProductOption.OrderabilityType.PREORDER)
            assertThat(soldInPrePacks).isTrue()
            assertThat(expectedShipDate).isNotNull()
            assertThat(expectedShipWindowDays).isEqualTo(5)
            assertThat(backorderedUntilDate).isNotNull()
            assertThat(stopSellingAt).isNotNull()
        }
        assertThat(listOf(dbOption).findWireCacheMismatch(listOf(wired))).isNull()
        assertThat(listOf(dbOption).findWireCacheMismatch(listOf(wired.copy(state = Product.State.SALES_PAUSED))))
            .isEqualTo(MismatchReason.FIELD_DIFFERS_SAME_VERSION)
        assertThat(listOf(dbOption).findWireCacheMismatch(listOf(wired.copy(version = DEFAULT_VERSION - 1))))
            .isEqualTo(MismatchReason.OPTION_VERSION_BEHIND)
    }

    @Test
    fun `returns null when real DbProductOption with all nullable compared fields null round-trips through toWire`() {
        val event = productOptionEvent()
        val dbOption = object : DbProductOption() {
            init {
                initialize(mockk<WriteSession>(relaxed = true), event)
                sync(event)
                version = DEFAULT_VERSION
                brandAvailability = null
            }
        }
        val wired = FakeWireAdapter.toWire(dbOption)

        with(dbOption) {
            assertThat(brandAvailability).isNull()
            assertThat(orderabilityType).isNull()
            assertThat(soldInPrePacks).isNull()
            assertThat(expectedShipDate).isNull()
            assertThat(expectedShipWindowDays).isNull()
            assertThat(backorderedUntilDate).isNull()
            assertThat(stopSellingAt).isNull()
        }
        assertThat(listOf(dbOption).findWireCacheMismatch(listOf(wired))).isNull()
    }

    @ParameterizedTest(name = "returns {1} when cached option {0} differs from db")
    @MethodSource("fieldMismatchCases")
    fun `returns expected mismatch reason when a cached option scalar field differs from db`(
        fieldName: String,
        expectedReason: MismatchReason,
        mutateCached: (LayoutProductOption) -> LayoutProductOption,
    ) {
        val optionToken = Token.generate<PRODUCT_OPTION>()

        val result = ProductOptionsWireCacheMismatchDetector.findMismatch(
            cachedOptions = listOf(mutateCached(ProductOptionsWireCacheTestFixtures.layoutProductOption(optionToken.id))),
            dbOptions = listOf(ProductOptionsWireCacheTestFixtures.optionSnapshot(optionToken)),
        )

        assertThat(result).`as`(fieldName).isEqualTo(expectedReason)
    }

    companion object {
        @JvmStatic
        fun fieldMismatchCases(): List<Arguments> = listOf(
            mismatch("version (older)", MismatchReason.OPTION_VERSION_BEHIND) { it.copy(version = DEFAULT_VERSION - 1) },
            mismatch("version (null)", MismatchReason.OPTION_VERSION_BEHIND) { it.copy(version = null) },
            mismatch("state", MismatchReason.FIELD_DIFFERS_SAME_VERSION) { it.copy(state = Product.State.SALES_PAUSED) },
            mismatch("lifecycleState", MismatchReason.FIELD_DIFFERS_SAME_VERSION) {
                it.copy(lifecycleState = Product.LifecycleState.UNPUBLISHED)
            },
            mismatch("brandAvailability", MismatchReason.FIELD_DIFFERS_SAME_VERSION) { it.copy(brandAvailability = null) },
            mismatch("orderabilityType", MismatchReason.FIELD_DIFFERS_SAME_VERSION) {
                it.copy(orderabilityType = ProductOption.OrderabilityType.PREORDER)
            },
            mismatch("soldInPrePacks", MismatchReason.FIELD_DIFFERS_SAME_VERSION) { it.copy(soldInPrePacks = true) },
            mismatch("expectedShipDate", MismatchReason.FIELD_DIFFERS_SAME_VERSION) { it.copy(expectedShipDate = null) },
            mismatch("expectedShipWindowDays", MismatchReason.FIELD_DIFFERS_SAME_VERSION) {
                it.copy(expectedShipWindowDays = null)
            },
            mismatch("backorderedUntilDate", MismatchReason.FIELD_DIFFERS_SAME_VERSION) {
                it.copy(backorderedUntilDate = null)
            },
            mismatch("stopSellingAt", MismatchReason.FIELD_DIFFERS_SAME_VERSION) { it.copy(stopSellingAt = null) },
        )
    }
}

private fun mismatch(
    fieldName: String,
    expectedReason: MismatchReason,
    mutate: (LayoutProductOption) -> LayoutProductOption,
): Arguments {
    return Arguments.of(fieldName, expectedReason, mutate)
}

private fun productOptionEvent(
    orderabilityType: ProductOption.OrderabilityType? = null,
    expectedShipDateMillis: Long? = null,
    expectedShipWindowDays: Int? = null,
    soldInPrePacks: Boolean? = null,
    brandAvailability: Product.BrandAvailability = Product.BrandAvailability.IN_STOCK,
    backorderedUntilDateMillis: Long? = null,
    stopSellingAtMillis: Long? = null,
): ProductOptionEvent {
    return ProductOptionEvent(
        token = Token.generate<PRODUCT_OPTION>(),
        version = DEFAULT_VERSION,
        lifecycleState = Product.LifecycleState.PUBLISHED,
        state = Product.State.FOR_SALE,
        productToken = Token.generate<PRODUCT>(),
        brandCode = null,
        globalTradeItemNumber = null,
        prices = listOf(),
        orderabilityType = orderabilityType,
        expectedShipDate = expectedShipDateMillis?.toDateTime(),
        expectedShipWindowDays = expectedShipWindowDays,
        soldInPrePacks = soldInPrePacks,
        extraDataForCatalogSync = ProductOptionEvent.ExtraDataForCatalogSync(
            physicalMeasurements = Measurements(),
            createdAt = CREATED_AT_MILLIS.toDateTime(),
            brandAvailability = brandAvailability,
            backorderedUntilDate = backorderedUntilDateMillis?.toDateTime(),
            stopSellingAt = stopSellingAtMillis?.toDateTime(),
        ),
        name = "Option",
        brandToken = Token.generate<BRAND>(),
        brandAvailability = brandAvailability,
    )
}
