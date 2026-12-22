package com.faire.carts.v2

import com.faire.carts.producers.CartInformationProducer.CartInformation
import com.faire.core.protos.diff.DiffError
import com.faire.core.protos.diff.ProtoDiffer
import com.faire.proto.carts.BrandCartV2
import com.faire.proto.data.CollaborationInfo

private const val BRAND_CARTS_FIELD = "brandCartsV2"
private const val MISSING_BRAND_MARKER = "brandToken"
private const val DUPLICATE_BRAND_MARKER = "duplicateBrandToken"
private const val ORDER_MARKER = "order"
private const val IGNORED_BY_PROTO_DIFFER_MARKER = "ignoredByProtoDiffer"
private const val MAX_BRAND_CART_PATHS = 20

internal object CartInformationFieldDiffer {
    private val COMPARED_FIELDS: List<Pair<String, (CartInformation) -> Any?>> = listOf(
        BRAND_CARTS_FIELD to CartInformation::brandCartsV2,
        "cartStats" to CartInformation::cartStats,
        "cartToken" to CartInformation::cartToken,
        "nextCursor" to CartInformation::nextCursor,
        "nuxToastMessagesByBrand" to CartInformation::nuxToastMessagesByBrand,
        "updatedShipmentGroupsByBrand" to CartInformation::updatedShipmentGroupsByBrand,
        "visitFeaturedCartItemUpdates" to CartInformation::visitFeaturedCartItemUpdates,
    )

    private val ROOT_PATH = BrandCartV2::class.java.simpleName

    fun diff(expected: CartInformation, actual: CartInformation): CartInformationDiff {
        val normalizedActual = actual.copy(
            brandCartsV2 = withLateCollaboratorsAccepted(served = expected.brandCartsV2, shadow = actual.brandCartsV2),
        )
        val mismatchedFields = COMPARED_FIELDS
            .filter { (_, field) -> field(expected) != field(normalizedActual) }
            .map { (name, _) -> name }
        return CartInformationDiff(
            mismatchedFields = mismatchedFields,
            mismatchedBrandCartPaths = if (BRAND_CARTS_FIELD in mismatchedFields) {
                mismatchedBrandCartPaths(expected = expected.brandCartsV2, actual = normalizedActual.brandCartsV2)
            } else {
                listOf()
            },
            onlyCollaboratorsDiffer = mismatchedFields.isEmpty() && expected.brandCartsV2 != actual.brandCartsV2,
        )
    }

    private fun withLateCollaboratorsAccepted(served: List<BrandCartV2>, shadow: List<BrandCartV2>): List<BrandCartV2> {
        val servedByBrand = served.associateBy { it.brandToken }
        return shadow.map { shadowBrandCart ->
            val servedBrandCart = servedByBrand[shadowBrandCart.brandToken] ?: return@map shadowBrandCart
            shadowBrandCart.copy(
                collaborators = if (shadowBrandCart.collaborators.containsAll(servedBrandCart.collaborators)) {
                    servedBrandCart.collaborators
                } else {
                    shadowBrandCart.collaborators
                },
                collaborationInfo = if (
                    isExplainedByLateCollaborator(servedBrandCart.collaborationInfo, shadowBrandCart.collaborationInfo)
                ) {
                    servedBrandCart.collaborationInfo
                } else {
                    shadowBrandCart.collaborationInfo
                },
            )
        }
    }

    private fun isExplainedByLateCollaborator(served: CollaborationInfo?, shadow: CollaborationInfo?): Boolean {
        if (served == null) {
            return true
        }
        if (shadow == null) {
            return false
        }
        val servedSecondary = served.secondaryCartCollaborator
        return shadow.primaryCartCollaborator == served.primaryCartCollaborator &&
            (servedSecondary == null || servedSecondary == shadow.secondaryCartCollaborator) &&
            (shadow.totalCollaboratorCount ?: 0) >= (served.totalCollaboratorCount ?: 0)
    }

    private fun mismatchedBrandCartPaths(expected: List<BrandCartV2>, actual: List<BrandCartV2>): List<String> {
        val expectedByBrand = expected.associateBy { it.brandToken }
        val actualByBrand = actual.associateBy { it.brandToken }
        val hasMissingBrands = expectedByBrand.keys != actualByBrand.keys
        val hasDuplicateBrands = expectedByBrand.size != expected.size || actualByBrand.size != actual.size
        val markers = mutableListOf<String>()
        if (hasMissingBrands) {
            markers.add(MISSING_BRAND_MARKER)
        }
        if (hasDuplicateBrands) {
            markers.add(DUPLICATE_BRAND_MARKER)
        }
        if (!hasMissingBrands && !hasDuplicateBrands && expected.map { it.brandToken } != actual.map { it.brandToken }) {
            markers.add(ORDER_MARKER)
        }
        val paths = sortedSetOf<String>()
        for ((brandToken, expectedBrandCart) in expectedByBrand) {
            val actualBrandCart = actualByBrand[brandToken] ?: continue
            val protoDiff = ProtoDiffer.diff(expectedBrandCart, actualBrandCart)
            protoDiff.diffs.mapTo(paths) { it.path.relativeToRoot() }
            protoDiff.errors.mapTo(paths) { it.toPath() }
        }
        if (markers.isEmpty() && paths.isEmpty()) {
            markers.add(IGNORED_BY_PROTO_DIFFER_MARKER)
        }
        return (markers + paths).take(MAX_BRAND_CART_PATHS)
    }

    private fun DiffError.toPath(): String = "${path.relativeToRoot()} (diff error: ${exception.javaClass.simpleName})"

    private fun String.relativeToRoot(): String = if (this == ROOT_PATH) "root" else removePrefix("$ROOT_PATH.")
}

/**
 * Result of comparing the served cart information with the shadow one. Collaborators are inserted asynchronously
 * after a brand is added, so the shadow may see collaborators the served response did not. A brand cart's
 * `collaborators` count as matching when the shadow's are a superset of the served ones, and its `collaborationInfo`
 * when the served one is null, or the shadow keeps the same primary, the same secondary when the served one has one,
 * and a count no lower. [onlyCollaboratorsDiffer] is true when such differences are the only ones; any other
 * collaborator difference is a `brandCartsV2` mismatch.
 *
 * [mismatchedBrandCartPaths] lists the nested [ProtoDiffer] paths that differ between brand carts of the same brand
 * (relative to [BrandCartV2], at most [MAX_BRAND_CART_PATHS]), and is never empty when `brandCartsV2` differs. Markers
 * come first: `brandToken` for brand carts present on only one side, `duplicateBrandToken` for a brand with more than
 * one brand cart on either side, `order` for the same brand carts in a different order, and `ignoredByProtoDiffer`
 * when the brand carts differ only in fields [ProtoDiffer] ignores, such as `diffIgnore` timestamps.
 */
internal data class CartInformationDiff(
    val mismatchedFields: List<String>,
    val mismatchedBrandCartPaths: List<String>,
    val onlyCollaboratorsDiffer: Boolean,
)
