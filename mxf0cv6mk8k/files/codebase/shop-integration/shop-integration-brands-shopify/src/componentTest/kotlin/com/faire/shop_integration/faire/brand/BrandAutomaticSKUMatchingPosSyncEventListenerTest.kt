package com.faire.shop_integration.faire.brand

import com.faire.changetracking.ChangeSet
import com.faire.changetracking.MutableChangeSet
import com.faire.changetracking.MutableCollectionChangeSet
import com.faire.changetracking.PropertyChange
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER_POS_BRAND_LINK
import com.faire.common.TokenType.RETAILER_POS_LINK
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.toId
import com.faire.shop_integration.faire.brand.product_match.BrandProductOptionMatcher
import com.faire.shop_integration.link.brand.BrandLinkQueries
import com.faire.shop_integration.link.brand.DbBrandLink
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductOption
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_LINKING)
internal class BrandAutomaticSKUMatchingPosSyncEventListenerTest {
    private val transactor = mockk<Transactor>()
    private val brandProductOptionMatcher = mockk<BrandProductOptionMatcher>()
    private val session = mockk<ReadSession>()

    private val listener = BrandAutomaticSKUMatchingPosSyncEventListener(
        transactor = transactor,
        brandProductOptionMatcher = brandProductOptionMatcher,
    )

    private val posLinkToken = "rposl_123".toToken<RETAILER_POS_LINK>()
    private val posProductId = 456.toId<DbPosProduct>()
    private val brandLinkId = 999.toId<DbBrandLink>()

    private var matcherCall: MatcherCall? = null

    @BeforeEach
    fun setUp() {
        mockkObject(BrandLinkQueries)

        every { transactor.callPrimaryReadOnly<Any?>(any(), any()) } answers {
            val block = secondArg<(ReadSession) -> Any?>()
            block(session)
        }

        every {
            brandProductOptionMatcher.runAutomaticSkuMatcher(
                brandLinkId = any(),
                createdOptionSkus = any(),
                deletedOptionSkus = any(),
                updatedOptionSkusBefore = any(),
                updatedOptionSkusAfter = any(),
            )
        } answers {
            matcherCall = MatcherCall(
                brandLinkId = firstArg(),
                createdOptionSkus = secondArg(),
                deletedOptionSkus = thirdArg(),
                updatedOptionSkusBefore = arg(3),
                updatedOptionSkusAfter = arg(4),
            )
        }

        setActiveBrandLink(automaticProductMatching = true)
    }

    @AfterEach
    fun tearDown() {
        unmockkObject(BrandLinkQueries)
    }

    @Test
    fun `runs the matcher with the sku of a newly added option`() {
        val optionId = posOptionIdWithSku(sku = "NEW-SKU")
        val changeSet = optionsChangeSet(added = setOf(optionId))

        listener.onPosProductUpdated(posLinkToken, posProductId, changeSet)

        assertThat(matcherCall).isEqualTo(
            MatcherCall(
                brandLinkId = brandLinkId,
                createdOptionSkus = setOf("NEW-SKU"),
                deletedOptionSkus = setOf(),
                updatedOptionSkusBefore = setOf(),
                updatedOptionSkusAfter = setOf(),
            ),
        )
    }

    @Test
    fun `runs the matcher with the sku of a removed option`() {
        val optionId = posOptionIdWithSku(sku = "REMOVED-SKU")
        val changeSet = optionsChangeSet(removed = setOf(optionId))

        listener.onPosProductUpdated(posLinkToken, posProductId, changeSet)

        assertThat(matcherCall).isEqualTo(
            MatcherCall(
                brandLinkId = brandLinkId,
                createdOptionSkus = setOf(),
                deletedOptionSkus = setOf("REMOVED-SKU"),
                updatedOptionSkusBefore = setOf(),
                updatedOptionSkusAfter = setOf(),
            ),
        )
    }

    @Test
    fun `runs the matcher with the before and after sku of an updated option`() {
        val optionId = 111.toId<DbPosProductOption>()
        val itemChangeSet = MutableChangeSet()
        itemChangeSet += PropertyChange.Scalar(
            property = DbPosProductOption::sku,
            oldValue = "OLD-SKU",
            newValue = "NEW-SKU",
        )
        val changeSet = optionsChangeSet(updated = mapOf(optionId to itemChangeSet))

        listener.onPosProductUpdated(posLinkToken, posProductId, changeSet)

        assertThat(matcherCall).isEqualTo(
            MatcherCall(
                brandLinkId = brandLinkId,
                createdOptionSkus = setOf(),
                deletedOptionSkus = setOf(),
                updatedOptionSkusBefore = setOf("OLD-SKU"),
                updatedOptionSkusAfter = setOf("NEW-SKU"),
            ),
        )
    }

    @Test
    fun `treats an option being un-deleted as an added sku`() {
        val optionId = posOptionIdWithSku(sku = "RELISTED-SKU")
        val itemChangeSet = MutableChangeSet()
        itemChangeSet += PropertyChange.Scalar(
            property = DbPosProductOption::deleted,
            oldValue = true,
            newValue = false,
        )
        val changeSet = optionsChangeSet(updated = mapOf(optionId to itemChangeSet))

        listener.onPosProductUpdated(posLinkToken, posProductId, changeSet)

        assertThat(matcherCall).isEqualTo(
            MatcherCall(
                brandLinkId = brandLinkId,
                createdOptionSkus = setOf("RELISTED-SKU"),
                deletedOptionSkus = setOf(),
                updatedOptionSkusBefore = setOf(),
                updatedOptionSkusAfter = setOf(),
            ),
        )
    }

    @Test
    fun `does nothing when the product's options did not change`() {
        listener.onPosProductUpdated(posLinkToken, posProductId, ChangeSet.EMPTY)

        assertThat(matcherCall).isNull()
    }

    @Test
    fun `does nothing when no active brand link is found for the pos link`() {
        every { BrandLinkQueries.findActiveByPosLinkToken(any(), posLinkToken) } returns null
        val changeSet = optionsChangeSet(added = setOf(posOptionIdWithSku(sku = "SOME-SKU")))

        listener.onPosProductUpdated(posLinkToken, posProductId, changeSet)

        assertThat(matcherCall).isNull()
    }

    @Test
    fun `does nothing when automatic product matching is disabled on the brand link`() {
        setActiveBrandLink(automaticProductMatching = false)
        val changeSet = optionsChangeSet(added = setOf(posOptionIdWithSku(sku = "SOME-SKU")))

        listener.onPosProductUpdated(posLinkToken, posProductId, changeSet)

        assertThat(matcherCall).isNull()
    }

    @Test
    fun `does nothing when the only changed options have no sku`() {
        val optionId = posOptionIdWithSku(sku = null)
        val changeSet = optionsChangeSet(added = setOf(optionId))

        listener.onPosProductUpdated(posLinkToken, posProductId, changeSet)

        assertThat(matcherCall).isNull()
    }

    private fun posOptionIdWithSku(sku: String?): Id<DbPosProductOption> {
        val optionId = (100L + sku.hashCode()).toId<DbPosProductOption>()
        val dbPosProductOption = mockk<DbPosProductOption> {
            every { this@mockk.sku } returns sku
        }
        every { session.load(DbPosProductOption::class.java, optionId) } returns dbPosProductOption
        return optionId
    }

    private fun optionsChangeSet(
        added: Set<Id<DbPosProductOption>> = setOf(),
        removed: Set<Id<DbPosProductOption>> = setOf(),
        updated: Map<Id<DbPosProductOption>, ChangeSet> = mapOf(),
    ): ChangeSet {
        val collectionChangeSet = MutableCollectionChangeSet.create(
            added = added,
            removed = removed,
            updated = updated,
        )
        return collectionChangeSet.toChangeSet(DbPosProduct::options)
    }

    private fun setActiveBrandLink(automaticProductMatching: Boolean) {
        val mockFaireBrand = mockk<DbFaireBrand>(relaxed = true) {
            every { token } returns "b_123".toToken<BRAND>()
        }
        val mockBrandLink = mockk<DbBrandLink>(relaxed = true) {
            every { id } returns brandLinkId
            every { token } returns "rposbl_123".toToken<RETAILER_POS_BRAND_LINK>()
            every { this@mockk.automaticProductMatching } returns automaticProductMatching
            every { faire_brand } returns mockFaireBrand
        }
        every { BrandLinkQueries.findActiveByPosLinkToken(any(), posLinkToken) } returns mockBrandLink
    }

    private data class MatcherCall(
        val brandLinkId: Id<DbBrandLink>,
        val createdOptionSkus: Set<String>,
        val deletedOptionSkus: Set<String>,
        val updatedOptionSkusBefore: Set<String>,
        val updatedOptionSkusAfter: Set<String>,
    )
}
