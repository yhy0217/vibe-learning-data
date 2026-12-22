package com.faire.shop_integration.faire.brand.product_match

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.mapToSet
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.persistence.toId
import com.faire.proto.data.Product
import com.faire.shop_integration.BrandProductOptionMatchDetails.MatchStatus
import com.faire.shop_integration.faire.brand.DbFaireBrandProduct
import com.faire.shop_integration.faire.brand.DbFaireBrandProductOption
import com.faire.shop_integration.link.brand.DbBrandLink
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductOption
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_STATUS_SYNC)
internal class FaireUnlistTargetResolverTest {
    private val session = mockk<ReadSession>(relaxed = true)
    private val brandLinkId = 1.toId<DbBrandLink>()
    private var nextPosOptionId = 1L
    private var nextPosProductId = 1L

    @Test
    fun `unlists only the deleted options when a sibling option is still sold on the pos`() {
        val product = TestFaireProduct()
        val deletedOption = product.addOption()
        val liveOption = product.addOption()
        val deletedMatch = createMatch(deletedOption, isPosOptionDeleted = true)
        createMatch(liveOption, isPosOptionDeleted = false)

        val targets = resolve(listOf(deletedMatch))

        with(targets) {
            assertThat(productTokens).isEmpty()
            assertThat(optionTargets).hasSize(1)
        }
        with(targets.optionTargets.single()) {
            assertThat(productToken).isEqualTo(product.token)
            assertThat(brandToken).isEqualTo(product.brandToken)
            assertThat(optionTokens).containsExactly(deletedOption.token)
        }
    }

    @Test
    fun `takes no action when no pos options were deleted`() {
        val product = TestFaireProduct()
        val liveMatch = createMatch(product.addOption(), isPosOptionDeleted = false)

        val targets = FaireUnlistTargetResolver.resolveUnlistTargets(
            session = session,
            brandLinkId = brandLinkId,
            deletedPosOptionIds = setOf(),
            matchesForDeletedPosOptions = listOf(liveMatch.entity),
        )

        assertThat(targets).isEqualTo(FaireUnlistTargets.EMPTY)
    }

    @Test
    fun `takes no action when the deleted pos options have no faire matches`() {
        val product = TestFaireProduct()
        val deletedMatch = createMatch(product.addOption(), isPosOptionDeleted = true)

        val targets = FaireUnlistTargetResolver.resolveUnlistTargets(
            session = session,
            brandLinkId = brandLinkId,
            deletedPosOptionIds = setOf(deletedMatch.posOptionId),
            matchesForDeletedPosOptions = listOf(),
        )

        assertThat(targets).isEqualTo(FaireUnlistTargets.EMPTY)
    }

    @Test
    fun `keeps an option live when it is still matched to another pos option that was not deleted`() {
        val product = TestFaireProduct()
        val option = product.addOption()
        val deletedMatch = createMatch(option, isPosOptionDeleted = true)
        createMatch(option, isPosOptionDeleted = false)

        val targets = resolve(listOf(deletedMatch))

        assertThat(targets).isEqualTo(FaireUnlistTargets.EMPTY)
    }

    @Test
    fun `does not unlist the whole product when one of its options was never matched`() {
        val product = TestFaireProduct()
        val matchedOption = product.addOption()
        product.addOption()
        val deletedMatch = createMatch(matchedOption, isPosOptionDeleted = true)

        val targets = resolve(listOf(deletedMatch))

        with(targets) {
            assertThat(productTokens).isEmpty()
            assertThat(optionTargets.single().optionTokens).containsExactly(matchedOption.token)
        }
    }

    @Test
    fun `does not unlist the whole product when a sibling option is ignored but still live on the pos`() {
        val product = TestFaireProduct()
        val deletedOption = product.addOption()
        val ignoredOption = product.addOption()
        val deletedMatch = createMatch(deletedOption, isPosOptionDeleted = true)
        createMatch(ignoredOption, isPosOptionDeleted = false, matchStatus = MatchStatus.IGNORED)

        val targets = resolve(listOf(deletedMatch))

        with(targets) {
            assertThat(productTokens).isEmpty()
            assertThat(optionTargets.single().optionTokens).containsExactly(deletedOption.token)
        }
    }

    @Test
    fun `does not unlist an option that is already unpublished on faire`() {
        val product = TestFaireProduct()
        val unpublishedOption = product.addOption(lifecycleState = Product.LifecycleState.UNPUBLISHED)
        val liveOption = product.addOption()
        val deletedMatch = createMatch(unpublishedOption, isPosOptionDeleted = true)
        createMatch(liveOption, isPosOptionDeleted = false)

        val targets = resolve(listOf(deletedMatch))

        assertThat(targets).isEqualTo(FaireUnlistTargets.EMPTY)
    }

    private fun resolve(matches: List<TestPosMatch>): FaireUnlistTargets {
        return FaireUnlistTargetResolver.resolveUnlistTargets(
            session = session,
            brandLinkId = brandLinkId,
            deletedPosOptionIds = matches.mapToSet { it.posOptionId },
            matchesForDeletedPosOptions = matches.map { it.entity },
        )
    }

    private fun createMatch(
        option: TestFaireOption,
        isPosOptionDeleted: Boolean,
        matchBrandLinkId: Id<DbBrandLink> = brandLinkId,
        matchStatus: MatchStatus = MatchStatus.MATCHED,
        posProduct: TestPosProduct = newPosProduct(isDeleted = isPosOptionDeleted),
        includePosProductOption: Boolean = true,
    ): TestPosMatch {
        return option.addMatch(
            posOptionId = (nextPosOptionId++).toId(),
            isPosOptionDeleted = isPosOptionDeleted,
            matchBrandLinkId = matchBrandLinkId,
            matchStatus = matchStatus,
            posProduct = posProduct,
            includePosProductOption = includePosProductOption,
        )
    }

    private fun newPosProduct(isDeleted: Boolean = false): TestPosProduct {
        return TestPosProduct(
            id = (nextPosProductId++).toId(),
            isDeleted = isDeleted,
        )
    }
}

private class TestFaireProduct {
    val token = Token.generate<PRODUCT>()
    val brandToken = Token.generate<BRAND>()
    val entity: DbFaireBrandProduct = mockk(relaxed = true)

    private val allOptions = mutableSetOf<DbFaireBrandProductOption>()
    private val liveOptions = mutableListOf<DbFaireBrandProductOption>()

    init {
        every { entity.token } returns token
        every { entity.brand_token } returns brandToken
        every { entity.options } returns allOptions
        every { entity.undeletedOptions } returns liveOptions
    }

    fun addOption(
        lifecycleState: Product.LifecycleState = Product.LifecycleState.PUBLISHED,
        isSoftDeletedOnFaire: Boolean = false,
    ): TestFaireOption {
        val option = TestFaireOption(
            product = entity,
            lifecycleState = if (isSoftDeletedOnFaire) Product.LifecycleState.SOFT_DELETED else lifecycleState,
        )
        allOptions += option.entity
        if (!isSoftDeletedOnFaire) {
            liveOptions += option.entity
        }
        return option
    }
}

private class TestFaireOption(product: DbFaireBrandProduct, lifecycleState: Product.LifecycleState) {
    val token = Token.generate<PRODUCT_OPTION>()
    val entity: DbFaireBrandProductOption = mockk(relaxed = true)

    private val matches = mutableSetOf<DbBrandProductOptionMatch>()

    init {
        every { entity.token } returns token
        every { entity.product } returns product
        every { entity.matches } returns matches
        every { entity.lifecycle_state2 } returns lifecycleState
    }

    fun addMatch(
        posOptionId: Id<DbPosProductOption>,
        isPosOptionDeleted: Boolean,
        matchBrandLinkId: Id<DbBrandLink>,
        matchStatus: MatchStatus,
        posProduct: TestPosProduct,
        includePosProductOption: Boolean,
    ): TestPosMatch {
        val match = TestPosMatch(
            faireProductOption = entity,
            posOptionId = posOptionId,
            isPosOptionDeleted = isPosOptionDeleted,
            matchBrandLinkId = matchBrandLinkId,
            matchStatus = matchStatus,
            posProduct = posProduct,
            includePosProductOption = includePosProductOption,
        )
        matches += match.entity
        return match
    }
}

private class TestPosProduct(
    id: Id<DbPosProduct>,
    isDeleted: Boolean,
) {
    val entity: DbPosProduct = mockk(relaxed = true)
    val liveOptions = mutableListOf<DbPosProductOption>()

    init {
        every { entity.id } returns id
        every { entity.deleted } returns isDeleted
        every { entity.undeletedOptions } returns liveOptions
    }
}

private class TestPosMatch(
    faireProductOption: DbFaireBrandProductOption,
    val posOptionId: Id<DbPosProductOption>,
    isPosOptionDeleted: Boolean,
    matchBrandLinkId: Id<DbBrandLink>,
    matchStatus: MatchStatus,
    posProduct: TestPosProduct,
    includePosProductOption: Boolean,
) {
    val entity: DbBrandProductOptionMatch = mockk(relaxed = true)
    val posProductOption: DbPosProductOption?

    init {
        posProductOption = when {
            !includePosProductOption -> null
            isPosOptionDeleted -> {
                val deletedOption = mockk<DbPosProductOption>(relaxed = true)
                every { deletedOption.id } returns posOptionId
                every { deletedOption.deleted } returns true
                every { deletedOption.product } returns posProduct.entity
                deletedOption
            }
            else -> {
                val liveOption = mockk<DbPosProductOption>(relaxed = true)
                every { liveOption.id } returns posOptionId
                every { liveOption.deleted } returns false
                every { liveOption.product } returns posProduct.entity
                posProduct.liveOptions += liveOption
                liveOption
            }
        }

        val brandLink = mockk<DbBrandLink>(relaxed = true)
        every { brandLink.id } returns matchBrandLinkId

        every { entity.faire_product_option } returns faireProductOption
        every { entity.pos_product_option } returns posProductOption
        every { entity.brand_link } returns brandLink
        every { entity.match_status } returns matchStatus
    }
}
