package com.faire.layout.proximity_insight

import com.faire.address.UberH3Index
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.persistence.BrandOrderProximityInsightRow
import com.faire.persistence.ReadSession
import com.faire.proto.data.BrandOrder
import com.faire.proximity_insight.BrandOrderedH3CellWriter
import com.faire.proximity_insight.BrandPageProximityInsightSetting.PROXIMITY_INSIGHT_RETENTION_HORIZON_MONTHS
import com.faire.proximity_insight.RetailerAddressSource
import com.faire.proximity_insight.RetailerStorefrontCells
import com.faire.proximity_insight.StorefrontH3CellResolver
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.Test

private val CELL_A = UberH3Index("872830828ffffff")
private val CELL_B = UberH3Index("872830829ffffff")
private val EARLIER = DateTime(2023, 1, 1, 0, 0)
private val LATER = DateTime(2024, 6, 1, 0, 0)

@TagProductArea(ProductArea.BRAND_PAGE)
internal class BrandOrderedH3CellMapUpdaterTest {
    private val settings = mockk<Settings>()
    private val storefrontH3CellResolver = FakeStorefrontH3CellResolver()
    private val brandOrderedH3CellWriter = RecordingBrandOrderedH3CellWriter()
    private val updater = BrandOrderedH3CellMapUpdater(
        settings = settings,
        storefrontH3CellResolver = storefrontH3CellResolver,
        brandOrderedH3CellWriter = brandOrderedH3CellWriter,
    )

    @Test
    fun `a qualifying order writes a row for every storefront cell`() {
        val retailerToken = Token.generate<RETAILER>()
        val brandToken = Token.generate<BRAND>()
        givenRetentionHorizonMonths(30)
        storefrontH3CellResolver.givenCells(retailerToken, setOf(CELL_A, CELL_B))

        updater.recordQualifyingOrders(
            listOf(brandOrderRow(retailerToken = retailerToken, brandToken = brandToken, sourceCreatedAt = LATER)),
        )

        assertThat(brandOrderedH3CellWriter.upserts).containsExactly(
            RecordingBrandOrderedH3CellWriter.Upsert(
                brandToken = brandToken,
                cellsToLastOrderedAt = mapOf(CELL_A to LATER, CELL_B to LATER),
                retentionHorizonMonths = 30,
            ),
        )
    }

    @Test
    fun `orders across many brands are written in a single call`() {
        val brandTokens = List(3) { Token.generate<BRAND>() }
        givenRetentionHorizonMonths(30)
        val retailerToken = Token.generate<RETAILER>()
        storefrontH3CellResolver.givenCells(retailerToken, setOf(CELL_A))

        updater.recordQualifyingOrders(
            brandTokens.map { brandToken ->
                brandOrderRow(retailerToken = retailerToken, brandToken = brandToken, sourceCreatedAt = LATER)
            },
        )

        assertThat(brandOrderedH3CellWriter.calls).hasSize(1)
        assertThat(brandOrderedH3CellWriter.calls.single().cellsToLastOrderedAtByBrandToken)
            .isEqualTo(brandTokens.associateWith { mapOf(CELL_A to LATER) })
    }

    @Test
    fun `a non-qualifying order produces no writes`() {
        val retailerToken = Token.generate<RETAILER>()
        givenRetentionHorizonMonths(30)
        storefrontH3CellResolver.givenCells(retailerToken, setOf(CELL_A))

        updater.recordQualifyingOrders(
            listOf(brandOrderRow(retailerToken = retailerToken, state = BrandOrder.State.CANCELED)),
        )

        assertThat(brandOrderedH3CellWriter.upserts).isEmpty()
        assertThat(storefrontH3CellResolver.resolveCount).isEqualTo(0)
    }

    @Test
    fun `a later order in the same cell keeps the later ordered-at`() {
        val retailerToken = Token.generate<RETAILER>()
        val brandToken = Token.generate<BRAND>()
        givenRetentionHorizonMonths(30)
        storefrontH3CellResolver.givenCells(retailerToken, setOf(CELL_A))

        updater.recordQualifyingOrders(
            listOf(
                brandOrderRow(retailerToken = retailerToken, brandToken = brandToken, sourceCreatedAt = EARLIER),
                brandOrderRow(retailerToken = retailerToken, brandToken = brandToken, sourceCreatedAt = LATER),
            ),
        )

        assertThat(brandOrderedH3CellWriter.upserts.single().cellsToLastOrderedAt).isEqualTo(mapOf(CELL_A to LATER))
    }

    @Test
    fun `an earlier order in the same cell does not move last-ordered-at backward`() {
        val retailerToken = Token.generate<RETAILER>()
        val brandToken = Token.generate<BRAND>()
        givenRetentionHorizonMonths(30)
        storefrontH3CellResolver.givenCells(retailerToken, setOf(CELL_A))

        updater.recordQualifyingOrders(
            listOf(
                brandOrderRow(retailerToken = retailerToken, brandToken = brandToken, sourceCreatedAt = LATER),
                brandOrderRow(retailerToken = retailerToken, brandToken = brandToken, sourceCreatedAt = EARLIER),
            ),
        )

        assertThat(brandOrderedH3CellWriter.upserts.single().cellsToLastOrderedAt).isEqualTo(mapOf(CELL_A to LATER))
    }

    @Test
    fun `a retailer placed by ship-to fallback is written to the map like any other`() {
        val retailerToken = Token.generate<RETAILER>()
        val brandToken = Token.generate<BRAND>()
        givenRetentionHorizonMonths(30)
        storefrontH3CellResolver.givenCells(
            retailerToken = retailerToken,
            cells = setOf(CELL_A),
            addressSource = RetailerAddressSource.SHIP_TO_FALLBACK,
        )

        updater.recordQualifyingOrders(
            listOf(brandOrderRow(retailerToken = retailerToken, brandToken = brandToken, sourceCreatedAt = LATER)),
        )

        assertThat(brandOrderedH3CellWriter.upserts).containsExactly(
            RecordingBrandOrderedH3CellWriter.Upsert(
                brandToken = brandToken,
                cellsToLastOrderedAt = mapOf(CELL_A to LATER),
                retentionHorizonMonths = 30,
            ),
        )
    }

    @Test
    fun `a retailer with no resolvable cells produces no writes`() {
        givenRetentionHorizonMonths(30)

        updater.recordQualifyingOrders(listOf(brandOrderRow()))

        assertThat(brandOrderedH3CellWriter.upserts).isEmpty()
    }

    @Test
    fun `a non-positive retention horizon produces no writes`() {
        val retailerToken = Token.generate<RETAILER>()
        givenRetentionHorizonMonths(0)
        storefrontH3CellResolver.givenCells(retailerToken, setOf(CELL_A))

        updater.recordQualifyingOrders(listOf(brandOrderRow(retailerToken = retailerToken)))

        assertThat(brandOrderedH3CellWriter.upserts).isEmpty()
        assertThat(storefrontH3CellResolver.resolveCount).isEqualTo(0)
    }

    @Test
    fun `storefront cells are resolved in bounded retailer chunks`() {
        givenRetentionHorizonMonths(30)
        val retailerTokens = List(ReadSession.BATCH_FETCH_CHUNK_SIZE + 1) { Token.generate<RETAILER>() }
        for (retailerToken in retailerTokens) {
            storefrontH3CellResolver.givenCells(retailerToken, setOf(CELL_A))
        }

        updater.recordQualifyingOrders(
            retailerTokens.map { retailerToken -> brandOrderRow(retailerToken = retailerToken) },
        )

        assertThat(storefrontH3CellResolver.resolvedTokenCounts)
            .containsExactly(ReadSession.BATCH_FETCH_CHUNK_SIZE, 1)
    }

    private fun givenRetentionHorizonMonths(retentionHorizonMonths: Int) {
        every { settings.get(PROXIMITY_INSIGHT_RETENTION_HORIZON_MONTHS) } returns retentionHorizonMonths
    }
}

private fun brandOrderRow(
    retailerToken: Token<RETAILER> = Token.generate(),
    brandToken: Token<BRAND> = Token.generate(),
    state: BrandOrder.State = BrandOrder.State.PROCESSING,
    isElevateOrder: Boolean = false,
    isSampleOrder: Boolean = false,
    sourceCreatedAt: DateTime = DateTime(2024, 1, 15, 0, 0),
): BrandOrderProximityInsightRow {
    return BrandOrderProximityInsightRow(
        brandToken = brandToken,
        retailerToken = retailerToken,
        state = state,
        isElevateOrder = isElevateOrder,
        isSampleOrder = isSampleOrder,
        sourceCreatedAt = sourceCreatedAt,
    )
}

private class FakeStorefrontH3CellResolver : StorefrontH3CellResolver {
    private val cellsByRetailerToken = mutableMapOf<Token<RETAILER>, RetailerStorefrontCells>()
    var resolveCount = 0
        private set
    val resolvedTokenCounts = mutableListOf<Int>()

    fun givenCells(
        retailerToken: Token<RETAILER>,
        cells: Set<UberH3Index>,
        addressSource: RetailerAddressSource = RetailerAddressSource.STOREFRONT,
    ) {
        cellsByRetailerToken[retailerToken] = RetailerStorefrontCells(
            cells = cells,
            addressSource = addressSource,
        )
    }

    override fun resolveCells(retailerToken: Token<RETAILER>): RetailerStorefrontCells? {
        return resolveCells(setOf(retailerToken))[retailerToken]
    }

    override fun resolveCells(
        retailerTokens: Set<Token<RETAILER>>,
    ): Map<Token<RETAILER>, RetailerStorefrontCells> {
        resolveCount++
        resolvedTokenCounts.add(retailerTokens.size)
        return cellsByRetailerToken.filterKeys { it in retailerTokens }
    }
}

private class RecordingBrandOrderedH3CellWriter : BrandOrderedH3CellWriter {
    val calls = mutableListOf<Call>()

    val upserts: List<Upsert>
        get() = calls.flatMap { call ->
            call.cellsToLastOrderedAtByBrandToken.map { (brandToken, cellsToLastOrderedAt) ->
                Upsert(
                    brandToken = brandToken,
                    cellsToLastOrderedAt = cellsToLastOrderedAt,
                    retentionHorizonMonths = call.retentionHorizonMonths,
                )
            }
        }

    override fun upsertCells(
        cellsToLastOrderedAtByBrandToken: Map<Token<BRAND>, Map<UberH3Index, DateTime>>,
        retentionHorizonMonths: Int,
    ) {
        calls.add(
            Call(
                cellsToLastOrderedAtByBrandToken = cellsToLastOrderedAtByBrandToken,
                retentionHorizonMonths = retentionHorizonMonths,
            ),
        )
    }

    data class Call(
        val cellsToLastOrderedAtByBrandToken: Map<Token<BRAND>, Map<UberH3Index, DateTime>>,
        val retentionHorizonMonths: Int,
    )

    data class Upsert(
        val brandToken: Token<BRAND>,
        val cellsToLastOrderedAt: Map<UberH3Index, DateTime>,
        val retentionHorizonMonths: Int,
    )
}
