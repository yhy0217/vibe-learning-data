package com.faire.shop_integration.faire.brand.admin.diagnostics

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.Product.LifecycleState
import com.faire.shop_integration.AdminShopifyProductDiagnosticsResponse.VariantLink
import com.faire.shop_integration.BrandProductOptionMatchDetails.BrandMatchSource
import com.faire.shop_integration.BrandProductOptionMatchDetails.MatchStatus
import com.faire.shop_integration.faire.brand.admin.diagnostics.sections.FaireOptionFacts
import com.faire.shop_integration.faire.brand.admin.diagnostics.sections.OptionMatchFacts
import com.faire.shop_integration.faire.brand.admin.diagnostics.sections.ProductMatchSnapshot
import com.faire.shop_integration.faire.brand.admin.diagnostics.sections.ReplicaFaireProductFacts
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BRAND_SHOPIFY_ADMIN)
internal class VariantLinkGraphBuilderTest {
    private val faireProductToken: Token<PRODUCT> = Token.generate()

    @Test
    fun `links each Shopify variant to the Faire option it's matched to`() {
        val red = DiagnosticFixtures.faireOption(productToken = faireProductToken, name = "Red")
        val context = DiagnosticFixtures.context(
            product = DiagnosticFixtures.product(variants = listOf(DiagnosticFixtures.variant(id = 1))),
            matches = matchesOf(listOf(DiagnosticFixtures.match(posOptionId = 1, faireOption = red)), listOf(red)),
        )

        assertThat(VariantLinkGraphBuilder.build(context)).containsExactly(
            VariantLink(
                shopifyVariantId = "variant-1",
                shopifyVariantLabel = "Red1",
                shopifyVariantDeleted = false,
                faireOptionToken = red.token.toString(),
                faireOptionName = "Red",
                faireProductToken = faireProductToken.toString(),
                matchStatus = MatchStatus.MATCHED,
                matchSource = BrandMatchSource.AUTOMATIC_BY_OPTION_IMPORT,
                faireOptionLifecycleState = LifecycleState.PUBLISHED,
            ),
        )
    }

    @Test
    fun `shows a deleted Faire option and product on the Faire side of the link`() {
        val red = DiagnosticFixtures.faireOption(
            productToken = faireProductToken,
            lifecycleState = LifecycleState.SOFT_DELETED,
        )
        val context = DiagnosticFixtures.context(
            product = DiagnosticFixtures.product(variants = listOf(DiagnosticFixtures.variant(id = 1))),
            matches = matchesOf(
                matches = listOf(DiagnosticFixtures.match(posOptionId = 1, faireOption = red)),
                faireOptions = listOf(red),
                faireProducts = listOf(
                    ReplicaFaireProductFacts(
                        token = faireProductToken,
                        variationNames = setOf(),
                        lifecycleState = LifecycleState.SOFT_DELETED,
                    ),
                ),
            ),
        )

        with(VariantLinkGraphBuilder.build(context).single()) {
            assertThat(faireOptionLifecycleState).isEqualTo(LifecycleState.SOFT_DELETED)
            assertThat(faireProductLifecycleState).isEqualTo(LifecycleState.SOFT_DELETED)
        }
    }

    @Test
    fun `leaves the Faire option details unset when the matched option isn't in the replica`() {
        val missing = DiagnosticFixtures.faireOption(productToken = faireProductToken)
        val context = DiagnosticFixtures.context(
            product = DiagnosticFixtures.product(variants = listOf(DiagnosticFixtures.variant(id = 1))),
            matches = matchesOf(
                matches = listOf(DiagnosticFixtures.match(posOptionId = 1, faireOption = missing)),
                faireOptions = listOf(),
            ),
        )

        with(VariantLinkGraphBuilder.build(context).single()) {
            assertThat(faireOptionToken).isEqualTo(missing.token.toString())
            assertThat(faireOptionName).isNull()
            assertThat(faireOptionLifecycleState).isNull()
            assertThat(faireProductToken).isNull()
        }
    }

    @Test
    fun `keeps an unmatched Shopify variant with no Faire side`() {
        val context = DiagnosticFixtures.context(
            product = DiagnosticFixtures.product(variants = listOf(DiagnosticFixtures.variant(id = 1, deleted = true))),
        )

        assertThat(VariantLinkGraphBuilder.build(context)).containsExactly(
            VariantLink(shopifyVariantId = "variant-1", shopifyVariantLabel = "Red1", shopifyVariantDeleted = true),
        )
    }

    @Test
    fun `lists every match row for a variant matched more than once`() {
        val red = DiagnosticFixtures.faireOption(productToken = faireProductToken, name = "Red")
        val crimson = DiagnosticFixtures.faireOption(name = "Crimson")
        val context = DiagnosticFixtures.context(
            product = DiagnosticFixtures.product(
                variants = listOf(DiagnosticFixtures.variant(id = 1), DiagnosticFixtures.variant(id = 2)),
            ),
            matches = matchesOf(
                matches = listOf(
                    DiagnosticFixtures.match(posOptionId = 1, faireOption = red),
                    DiagnosticFixtures.match(posOptionId = 1, faireOption = crimson, status = MatchStatus.UNMATCHED),
                ),
                faireOptions = listOf(red, crimson),
            ),
        )

        val links = VariantLinkGraphBuilder.build(context)

        assertThat(links.map { it.shopifyVariantId to it.faireOptionName })
            .containsExactly("variant-1" to "Red", "variant-1" to "Crimson", "variant-2" to null)
        assertThat(links.map { it.matchStatus }).containsExactly(MatchStatus.MATCHED, MatchStatus.UNMATCHED, null)
    }

    private fun matchesOf(
        matches: List<OptionMatchFacts>,
        faireOptions: List<FaireOptionFacts>,
        faireProducts: List<ReplicaFaireProductFacts> = listOf(),
    ): ProductMatchSnapshot =
        ProductMatchSnapshot(
            matches = matches,
            faireOptionsByToken = faireOptions.associateBy { it.token },
            replicaFaireProductsByToken = faireProducts.associateBy { it.token },
            importFlagsByOptionId = mapOf(),
        )
}
