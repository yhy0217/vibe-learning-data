package com.faire.shop_integration.faire.brand.sync.variant_import

import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.persistence.toId
import com.faire.proto.data.ProductOption.OrderabilityType
import com.faire.retailers.internal_service.InternalProductOption
import com.faire.shop_integration.BrandProductOptionMatchDetails.BrandMatchSource
import com.faire.shop_integration.BrandProductOptionMatchDetails.MatchStatus
import com.faire.shop_integration.faire.brand.sync.variant_import.OrphanedVariantImportOptionMatchResolver.ExistingMatch
import com.faire.shop_integration.link.brand.preorder_sync.PreorderOptionFields
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductOption
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val POS_PRODUCT_OPTION_ID = 7L
private const val OTHER_POS_PRODUCT_OPTION_ID = 8L
private const val FAIRE_OPTION_TOKEN = "po_orphaned"
private const val OTHER_FAIRE_OPTION_TOKEN = "po_other_orphaned"
private const val MATCHED_FAIRE_OPTION_TOKEN = "po_matched"
private const val SHIP_DATE = 1_800_000_000_000L
private const val LATER_SHIP_DATE = 1_800_086_400_000L
private const val SHIP_WINDOW_DAYS = 30L

@TagProductArea(ProductArea.BRAND_SHOPIFY_VARIANT_IMPORT)
internal class OrphanedVariantImportOptionMatchResolverTest {
    private val posProductOptionId = POS_PRODUCT_OPTION_ID.toId<DbPosProductOption>()
    private val otherPosProductOptionId = OTHER_POS_PRODUCT_OPTION_ID.toId<DbPosProductOption>()

    @Test
    fun `when the Faire option has no match row, it can be matched`() {
        assertThat(canMatch(existingMatchStatus = null)).isTrue()
    }

    @Test
    fun `when the Faire option has an automatic unmatched row with no Shopify variant, it can be matched`() {
        assertThat(canMatch(existingMatchStatus = MatchStatus.UNMATCHED)).isTrue()
    }

    @Test
    fun `when the brand manually unmatched the Faire option, it is left alone`() {
        assertThat(
            canMatch(existingMatchStatus = MatchStatus.UNMATCHED, existingMatchSource = BrandMatchSource.MANUAL),
        ).isFalse()
    }

    @Test
    fun `when the Faire option is ignored, it is left alone`() {
        assertThat(canMatch(existingMatchStatus = MatchStatus.IGNORED)).isFalse()
    }

    @Test
    fun `when the Faire option is matched to another Shopify variant, it is left alone`() {
        assertThat(
            canMatch(existingMatchStatus = MatchStatus.MATCHED, existingPosProductOptionId = posProductOptionId),
        ).isFalse()
    }

    @Test
    fun `when the Faire option keeps a deleted Shopify variant's unmatched row, it is left alone`() {
        assertThat(
            canMatch(existingMatchStatus = MatchStatus.UNMATCHED, existingPosProductOptionId = posProductOptionId),
        ).isFalse()
    }

    @Test
    fun `when an orphaned Faire option is a preorder, it was created with preorder fields`() {
        val createdWithPreorderFields = OrphanedVariantImportOptionMatchResolver.createdWithPreorderFields(
            orphanedFaireOptionTokensByPosOptionId = mapOf(
                posProductOptionId to FAIRE_OPTION_TOKEN.toToken<PRODUCT_OPTION>(),
                otherPosProductOptionId to OTHER_FAIRE_OPTION_TOKEN.toToken<PRODUCT_OPTION>(),
            ),
            faireOptions = listOf(
                InternalProductOption(token = FAIRE_OPTION_TOKEN, orderabilityType = OrderabilityType.PREORDER),
                InternalProductOption(token = OTHER_FAIRE_OPTION_TOKEN, orderabilityType = OrderabilityType.IMMEDIATE),
            ),
        )

        assertThat(createdWithPreorderFields).containsExactly(posProductOptionId)
    }

    @Test
    fun `when a preorder Faire option is not one of the orphaned options, it is left out`() {
        val createdWithPreorderFields = OrphanedVariantImportOptionMatchResolver.createdWithPreorderFields(
            orphanedFaireOptionTokensByPosOptionId = mapOf(posProductOptionId to FAIRE_OPTION_TOKEN.toToken<PRODUCT_OPTION>()),
            faireOptions = listOf(
                InternalProductOption(token = FAIRE_OPTION_TOKEN),
                InternalProductOption(token = OTHER_FAIRE_OPTION_TOKEN, orderabilityType = OrderabilityType.PREORDER),
            ),
        )

        assertThat(createdWithPreorderFields).isEmpty()
    }

    @Test
    fun `when the Faire option or the Shopify variant was matched after recovery read them, the option is dropped`() {
        val stillMatchable = OrphanedVariantImportOptionMatchResolver.stillMatchable(
            orphanedFaireOptionTokensByPosOptionId = mapOf(
                posProductOptionId to FAIRE_OPTION_TOKEN.toToken<PRODUCT_OPTION>(),
                otherPosProductOptionId to OTHER_FAIRE_OPTION_TOKEN.toToken<PRODUCT_OPTION>(),
            ),
            existingMatches = listOf(
                ExistingMatch(
                    faireOptionToken = FAIRE_OPTION_TOKEN.toToken<PRODUCT_OPTION>(),
                    matchStatus = MatchStatus.IGNORED,
                    matchSource = BrandMatchSource.MANUAL,
                    posProductOptionId = null,
                ),
                ExistingMatch(
                    faireOptionToken = MATCHED_FAIRE_OPTION_TOKEN.toToken<PRODUCT_OPTION>(),
                    matchStatus = MatchStatus.MATCHED,
                    matchSource = BrandMatchSource.MANUAL,
                    posProductOptionId = otherPosProductOptionId,
                ),
            ),
        )

        assertThat(stillMatchable).isEmpty()
    }

    @Test
    fun `when the Faire option has only an automatic unmatched row, the option stays matchable`() {
        val orphanedFaireOptionTokensByPosOptionId = mapOf(posProductOptionId to FAIRE_OPTION_TOKEN.toToken<PRODUCT_OPTION>())

        val stillMatchable = OrphanedVariantImportOptionMatchResolver.stillMatchable(
            orphanedFaireOptionTokensByPosOptionId = orphanedFaireOptionTokensByPosOptionId,
            existingMatches = listOf(
                ExistingMatch(
                    faireOptionToken = FAIRE_OPTION_TOKEN.toToken<PRODUCT_OPTION>(),
                    matchStatus = MatchStatus.UNMATCHED,
                    matchSource = BrandMatchSource.AUTOMATIC_BY_OPTION_IMPORT,
                    posProductOptionId = null,
                ),
            ),
        )

        assertThat(stillMatchable).isEqualTo(orphanedFaireOptionTokensByPosOptionId)
    }

    @Test
    fun `when Shopify dates changed since the orphaned preorder was created, its dates are stale`() {
        val staleDateOptionTokens = OrphanedVariantImportOptionMatchResolver.preorderOptionsWithStaleDates(
            orphanedFaireOptionTokensByPosOptionId = mapOf(
                posProductOptionId to FAIRE_OPTION_TOKEN.toToken<PRODUCT_OPTION>(),
                otherPosProductOptionId to OTHER_FAIRE_OPTION_TOKEN.toToken<PRODUCT_OPTION>(),
            ),
            faireOptions = listOf(
                preorderFaireOption(token = FAIRE_OPTION_TOKEN, expectedShipDate = SHIP_DATE),
                preorderFaireOption(token = OTHER_FAIRE_OPTION_TOKEN, expectedShipDate = SHIP_DATE),
            ),
            currentPreorderFieldsByPosOptionId = mapOf(
                posProductOptionId to preorderFields(expectedShipDate = LATER_SHIP_DATE),
                otherPosProductOptionId to preorderFields(expectedShipDate = SHIP_DATE),
            ),
        )

        assertThat(staleDateOptionTokens).containsExactly(FAIRE_OPTION_TOKEN.toToken<PRODUCT_OPTION>())
    }

    @Test
    fun `when the orphaned Faire option is not a preorder, its dates are not stale`() {
        val staleDateOptionTokens = OrphanedVariantImportOptionMatchResolver.preorderOptionsWithStaleDates(
            orphanedFaireOptionTokensByPosOptionId = mapOf(posProductOptionId to FAIRE_OPTION_TOKEN.toToken<PRODUCT_OPTION>()),
            faireOptions = listOf(InternalProductOption(token = FAIRE_OPTION_TOKEN, orderabilityType = OrderabilityType.IMMEDIATE)),
            currentPreorderFieldsByPosOptionId = mapOf(posProductOptionId to preorderFields(expectedShipDate = SHIP_DATE)),
        )

        assertThat(staleDateOptionTokens).isEmpty()
    }

    private fun preorderFaireOption(token: String, expectedShipDate: Long): InternalProductOption {
        return InternalProductOption(
            token = token,
            orderabilityType = OrderabilityType.PREORDER,
            expectedShipDate = expectedShipDate,
            expectedShipWindowDays = SHIP_WINDOW_DAYS,
        )
    }

    private fun preorderFields(expectedShipDate: Long): PreorderOptionFields {
        return PreorderOptionFields(
            orderabilityType = OrderabilityType.PREORDER,
            expectedShipDate = expectedShipDate,
            expectedShipWindowDays = SHIP_WINDOW_DAYS,
            stopSellingAt = null,
        )
    }

    private fun canMatch(
        existingMatchStatus: MatchStatus?,
        existingMatchSource: BrandMatchSource? = BrandMatchSource.AUTOMATIC_BY_OPTION_IMPORT,
        existingPosProductOptionId: Id<DbPosProductOption>? = null,
    ): Boolean {
        return OrphanedVariantImportOptionMatchResolver.canMatch(
            existingMatchStatus = existingMatchStatus,
            existingMatchSource = existingMatchSource,
            existingPosProductOptionId = existingPosProductOptionId,
        )
    }
}
