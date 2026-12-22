package com.faire.carts.v2

import com.faire.carts.producers.CartInformationProducer.CartInformation
import com.faire.common.Token
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.carts.BrandCartV2
import com.faire.proto.carts.CartItemV2
import com.faire.proto.data.CartCollaborator
import com.faire.proto.data.CollaborationInfo
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.MethodSource

@TagProductArea(ProductArea.CART)
internal class CartInformationFieldDifferTest {
    private val brandCart = BrandCartV2(brandToken = "b_served", brandName = "Served")
    private val cartInformation = CartInformation(
        brandCartsV2 = listOf(brandCart),
        cartStats = null,
        cartToken = Token.generate(),
        nextCursor = null,
    )

    @Test
    fun `reports no fields when the cart information is equal`() {
        val diff = CartInformationFieldDiffer.diff(cartInformation, cartInformation.copy())

        assertThat(diff).isEqualTo(
            CartInformationDiff(
                mismatchedFields = listOf(),
                mismatchedBrandCartPaths = listOf(),
                onlyCollaboratorsDiffer = false,
            ),
        )
    }

    @Test
    fun `reports only the field that differs`() {
        val actual = cartInformation.copy(nextCursor = "next")

        assertThat(CartInformationFieldDiffer.diff(cartInformation, actual).mismatchedFields)
            .containsExactly("nextCursor")
    }

    @Test
    fun `reports every field that differs`() {
        val actual = cartInformation.copy(
            brandCartsV2 = listOf(BrandCartV2(brandToken = "b_shadow")),
            cartToken = Token.generate(),
        )

        assertThat(CartInformationFieldDiffer.diff(cartInformation, actual).mismatchedFields)
            .containsExactly("brandCartsV2", "cartToken")
    }

    @Test
    fun `reports only collaborators differing when brand carts differ only in collaborator fields`() {
        val actual = cartInformation.copy(
            brandCartsV2 = listOf(
                brandCart.copy(
                    collaborators = listOf(COLLABORATOR),
                    collaborationInfo = CollaborationInfo(
                        primaryCartCollaborator = COLLABORATOR,
                        totalCollaboratorCount = 1,
                    ),
                ),
            ),
        )

        assertThat(CartInformationFieldDiffer.diff(cartInformation, actual)).isEqualTo(
            CartInformationDiff(
                mismatchedFields = listOf(),
                mismatchedBrandCartPaths = listOf(),
                onlyCollaboratorsDiffer = true,
            ),
        )
    }

    @Test
    fun `reports the brand cart paths that differ besides collaborators`() {
        val actual = cartInformation.copy(
            brandCartsV2 = listOf(
                brandCart.copy(
                    brandName = "Shadow",
                    state = BrandCartV2.State.ON_VACATION,
                    collaborators = listOf(COLLABORATOR),
                ),
            ),
        )

        assertThat(CartInformationFieldDiffer.diff(cartInformation, actual)).isEqualTo(
            CartInformationDiff(
                mismatchedFields = listOf("brandCartsV2"),
                mismatchedBrandCartPaths = listOf("brandName", "state"),
                onlyCollaboratorsDiffer = false,
            ),
        )
    }

    @Test
    fun `reports brandToken when a brand cart is present on only one side`() {
        val actual = cartInformation.copy(
            brandCartsV2 = listOf(brandCart, BrandCartV2(brandToken = "b_shadow")),
        )

        assertThat(CartInformationFieldDiffer.diff(cartInformation, actual).mismatchedBrandCartPaths)
            .containsExactly("brandToken")
    }

    @Test
    fun `reports order when the same brand carts are in a different order`() {
        val otherBrandCart = BrandCartV2(brandToken = "b_other")
        val expected = cartInformation.copy(brandCartsV2 = listOf(brandCart, otherBrandCart))
        val actual = cartInformation.copy(brandCartsV2 = listOf(otherBrandCart, brandCart))

        assertThat(CartInformationFieldDiffer.diff(expected, actual).mismatchedBrandCartPaths)
            .containsExactly("order")
    }

    @Test
    fun `reports duplicateBrandToken when a brand has more than one brand cart`() {
        val actual = cartInformation.copy(brandCartsV2 = listOf(brandCart, brandCart))

        assertThat(CartInformationFieldDiffer.diff(cartInformation, actual).mismatchedBrandCartPaths)
            .containsExactly("duplicateBrandToken")
    }

    @Test
    fun `reports only collaborators differing when the shadow adds a collaborator to the served ones`() {
        val servedInfo = CollaborationInfo(primaryCartCollaborator = COLLABORATOR, totalCollaboratorCount = 1)
        val expected = cartInformation.copy(
            brandCartsV2 = listOf(brandCart.copy(collaborators = listOf(COLLABORATOR), collaborationInfo = servedInfo)),
        )
        val actual = cartInformation.copy(
            brandCartsV2 = listOf(
                brandCart.copy(
                    collaborators = listOf(COLLABORATOR, LATE_COLLABORATOR),
                    collaborationInfo = servedInfo.copy(
                        secondaryCartCollaborator = LATE_COLLABORATOR,
                        totalCollaboratorCount = 2,
                    ),
                ),
            ),
        )

        val diff = CartInformationFieldDiffer.diff(expected, actual)

        assertThat(diff.mismatchedFields).isEmpty()
        assertThat(diff.onlyCollaboratorsDiffer).isTrue()
    }

    @Test
    fun `reports collaborators when the shadow is missing a served collaborator`() {
        val expected = cartInformation.copy(brandCartsV2 = listOf(brandCart.copy(collaborators = listOf(COLLABORATOR))))

        val diff = CartInformationFieldDiffer.diff(expected, cartInformation)

        assertThat(diff.mismatchedFields).containsExactly("brandCartsV2")
        assertThat(diff.mismatchedBrandCartPaths).containsExactly("collaborators")
        assertThat(diff.onlyCollaboratorsDiffer).isFalse()
    }

    @Test
    fun `reports collaborators when a served collaborator entry differs beyond its user token`() {
        val expected = cartInformation.copy(
            brandCartsV2 = listOf(brandCart.copy(collaborators = listOf(COLLABORATOR.copy(fullName = "Ada (you)")))),
        )
        val actual = cartInformation.copy(
            brandCartsV2 = listOf(brandCart.copy(collaborators = listOf(COLLABORATOR.copy(fullName = "Ada")))),
        )

        assertThat(CartInformationFieldDiffer.diff(expected, actual).mismatchedBrandCartPaths)
            .containsExactly("collaborators[0].fullName")
    }

    @ParameterizedTest
    @MethodSource("unexplainedCollaborationInfos")
    fun `reports collaborationInfo when the shadow's cannot come from a later collaborator`(
        shadowInfo: CollaborationInfo?,
    ) {
        val expected = cartInformation.copy(
            brandCartsV2 = listOf(brandCart.copy(collaborationInfo = SERVED_INFO_WITH_SECONDARY)),
        )
        val actual = cartInformation.copy(brandCartsV2 = listOf(brandCart.copy(collaborationInfo = shadowInfo)))

        val diff = CartInformationFieldDiffer.diff(expected, actual)

        assertThat(diff.mismatchedFields).containsExactly("brandCartsV2")
        assertThat(diff.mismatchedBrandCartPaths).isNotEmpty().allMatch { it.startsWith("collaborationInfo") }
    }

    @Test
    fun `reports the nested path of a cart item field that differs`() {
        val cartItem = CartItemV2(token = "ci_served", quantity = 2)
        val expected = cartInformation.copy(
            brandCartsV2 = listOf(brandCart.copy(cartItems = mapOf("ci_served" to cartItem))),
        )
        val actual = cartInformation.copy(
            brandCartsV2 = listOf(brandCart.copy(cartItems = mapOf("ci_served" to cartItem.copy(quantity = 3)))),
        )

        assertThat(CartInformationFieldDiffer.diff(expected, actual).mismatchedBrandCartPaths)
            .containsExactly("cartItems[ci_served].quantity")
    }

    @Test
    fun `reports ignoredByProtoDiffer when brand carts differ only in fields the proto differ ignores`() {
        val expected = cartInformation.copy(brandCartsV2 = listOf(brandCart.copy(lastItemAddedAt = 1)))
        val actual = cartInformation.copy(brandCartsV2 = listOf(brandCart.copy(lastItemAddedAt = 2)))

        val diff = CartInformationFieldDiffer.diff(expected, actual)

        assertThat(diff.mismatchedFields).containsExactly("brandCartsV2")
        assertThat(diff.mismatchedBrandCartPaths).containsExactly("ignoredByProtoDiffer")
    }

    @Test
    fun `does not report only collaborators differing when another field also differs`() {
        val actual = cartInformation.copy(
            brandCartsV2 = listOf(brandCart.copy(collaborators = listOf(COLLABORATOR))),
            nextCursor = "next",
        )

        val diff = CartInformationFieldDiffer.diff(cartInformation, actual)

        assertThat(diff.mismatchedFields).containsExactly("nextCursor")
        assertThat(diff.onlyCollaboratorsDiffer).isFalse()
    }

    companion object {
        private val COLLABORATOR = CartCollaborator(userToken = "u_collaborator")
        private val LATE_COLLABORATOR = CartCollaborator(userToken = "u_late")
        private val SERVED_INFO_WITH_SECONDARY = CollaborationInfo(
            primaryCartCollaborator = COLLABORATOR,
            secondaryCartCollaborator = LATE_COLLABORATOR,
            totalCollaboratorCount = 2,
        )

        @JvmStatic
        fun unexplainedCollaborationInfos(): List<CollaborationInfo?> = listOf(
            null,
            SERVED_INFO_WITH_SECONDARY.copy(primaryCartCollaborator = CartCollaborator(userToken = "u_other")),
            SERVED_INFO_WITH_SECONDARY.copy(secondaryCartCollaborator = null),
            SERVED_INFO_WITH_SECONDARY.copy(totalCollaboratorCount = 1),
        )
    }
}
