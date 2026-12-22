package com.faire.layout.retailer_homepage.evergreen_based_recommenders

import com.faire.category.CategoryPathIdentifiers.APPAREL_PATH_IDENTIFIER
import com.faire.common.Token
import com.faire.common.TokenType.IMAGE
import com.faire.images.ImageTags.SHOWROOM_CATEGORY_C1_PAGE_TITLE_IMAGE_TAG_PREFIX
import com.faire.layout.TestSetupHelper
import com.faire.products.taxonomy.getCategoryTreeNodeOrNull
import com.faire.products.taxonomy.updateCategoryTreeNode
import com.faire.proto.data.Image
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Layout-native replacement for the monolith
 * `com.faire.layout.retailer_homepage.evergreen_based_recommenders.ShowroomEvergreenRecommenderTestUtils`.
 *
 * The monolith version relied on `CategoryTestUtils.createCategoriesForTest()`,
 * `AdminUserTester.createPreorderCategoryTree()` and `AdminUserTester.addImageToCategoryTreeNode(...)`,
 * none of which exist in the layout service test env. This version uses [TestSetupHelper] to ensure
 * the apparel C1 category node exists and to attach the six showroom C1-page title images whose order is
 * determined by the numeric suffix of their tag (`${SHOWROOM_CATEGORY_C1_PAGE_TITLE_IMAGE_TAG_PREFIX}1..6`).
 */
@Singleton
internal class ShowroomEvergreenRecommenderTestUtils @Inject internal constructor(
    private val testSetupHelper: TestSetupHelper,
) {
    fun setUpShowroomEvergreenRecommender() {
        testSetupHelper.createCategoryTreeNode(
            pathIdentifier = APPAREL_PATH_IDENTIFIER,
            englishDisplayName = "Apparel",
        )

        // Order of images for showroom home feed educational layout is determined by the suffix of the image
        // tag (always mpp+_page_header_1, mpp+_page_header_2, ... regardless of upload order). We deliberately
        // attach the first two images out of order (2 then 1) followed by 3..6 to exercise that ordering.
        val images = ((2 downTo 1) + (3..6)).map { index ->
            Image(
                token = Token.generate<IMAGE>().id,
                url = "https://cdn.faire.com/images/image_$index.jpg",
                tags = listOf("$SHOWROOM_CATEGORY_C1_PAGE_TITLE_IMAGE_TAG_PREFIX$index"),
            )
        }

        val categoryNode = testSetupHelper.serviceEventFixture.getCategoryTreeNodeOrNull(APPAREL_PATH_IDENTIFIER)
            ?: return
        testSetupHelper.serviceEventFixture.updateCategoryTreeNode(categoryNode.token) { event ->
            event.copy(images = event.images + images)
        }
    }
}
