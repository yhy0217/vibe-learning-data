package com.faire.layout.browse_landing_page

import com.faire.category.CategoryTree
import com.faire.category.CategoryUrlIds.C1_GIFTS
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.images.ImageTags.C1_NAVIGATION_THUMBNAIL_IMAGE_TAG
import com.faire.navigation.Link
import com.faire.navigation.Text
import com.faire.navigation.ValidatedNavigationComponent.TextLinkWithImage
import com.faire.navigation.cards.NavigationSurfaceC1s
import com.faire.proto.data.Category
import com.faire.proto.data.Image
import com.faire.proto.data.NavigationExperimentKey

/**
 * Extra C1 url ids surfaced on the browse tab beyond [NavigationSurfaceC1s.URL_IDS]. These are
 * scoped to the Browse tab so other consumers of `NavigationSurfaceC1s` (desktop / mobile nav
 * cards) keep their existing C1 set — GIFTS already lives in the mobile card's separate top-grid.
 */
private val EXTRA_BROWSE_TAB_C1_URL_IDS = listOf(C1_GIFTS)

/**
 * C1 helpers shared by the Browse tab and the Home category pills, which show the same C1s when the
 * Browse tab is removed.
 */
@TagProductArea(ProductArea.NAVIGATION_TREE_UX)
object BrowseTabC1Links {
    fun resolveVisibleBrowseTabC1s(navigationTree: CategoryTree): List<Category> {
        return (NavigationSurfaceC1s.URL_IDS + EXTRA_BROWSE_TAB_C1_URL_IDS).mapNotNull { urlId ->
            navigationTree.findCategoryByNavigationPath(urlId)
                ?.takeIf { it.categoryNavigationStatus != Category.CategoryNavigationStatus.INACTIVE }
        }
    }

    fun buildC1TextLink(
        category: Category,
        identifier: String,
        experimentKeyValues: Pair<NavigationExperimentKey, String>? = null,
    ): TextLinkWithImage {
        return TextLinkWithImage(
            identifier = identifier,
            text = Text(
                localizedText = category.name,
            ),
            image = Image(
                url = BrowseTabTopGridImages.resolveC1NavigationImageUrl(category, C1_NAVIGATION_THUMBNAIL_IMAGE_TAG),
            ),
            link = Link(
                navigationPath = category.urlId,
            ),
            experimentKeyValues = setOfNotNull(experimentKeyValues),
        )
    }
}
