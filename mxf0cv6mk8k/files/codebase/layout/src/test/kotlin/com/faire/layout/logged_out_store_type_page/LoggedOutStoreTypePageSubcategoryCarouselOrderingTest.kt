package com.faire.layout.logged_out_store_type_page

import com.faire.category.CategoryTree
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.logged_out_store_type_page.LoggedOutStoreTypePageSubcategoryCarouselOrdering.orderedC2Candidates
import com.faire.localization.LocaleKey
import com.faire.proto.data.Category
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val C1_LEVEL = "C1"
private const val C2_LEVEL = "C2"

private const val WOMEN_C1_PATH = "women"
private const val WOMEN_APPAREL_PATH = "women|apparel_2"
private const val WOMEN_FOOTWEAR_PATH = "women|footwear_2"
private const val WOMEN_ACCESSORIES_PATH = "women|accessories_2"
private const val MEN_C1_PATH = "men"
private const val MEN_ACCESSORIES_PATH = "men|accessories_2"
private const val HOME_C1_PATH = "home_decor"
private const val HOME_CANDLES_PATH = "home_decor|candles"
private const val HOME_WALL_ART_PATH = "home_decor|wall_art"
private const val HOME_NEW_ARRIVALS_PATH = "home_decor|new_arrivals"
private const val FOOD_C1_PATH = "food_drink"
private const val FOOD_SNACKS_PATH = "food_drink|snacks"
private const val FOOD_COFFEE_PATH = "food_drink|coffee"

private const val WOMEN_URL_ID = "Women"
private const val MEN_URL_ID = "Men"
private const val HOME_URL_ID = "Home Decor"
private const val FOOD_URL_ID = "Food & Drink"
private const val APPAREL_URL_ID = "Apparel"
private const val FOOTWEAR_URL_ID = "Footwear"
private const val ACCESSORIES_URL_ID = "Accessories"
private const val CANDLES_URL_ID = "Candles"
private const val WALL_ART_URL_ID = "Wall Art"
private const val NEW_ARRIVALS_URL_ID = "New Arrivals"
private const val SNACKS_URL_ID = "Snacks"
private const val COFFEE_URL_ID = "Coffee"

@TagProductArea(ProductArea.LOGGED_OUT_RETAILERS)
internal class LoggedOutStoreTypePageSubcategoryCarouselOrderingTest {
    @Test
    fun `orderedC2Candidates orders Dynamo-ranked top-C1 C2s first then remaining top-C1 children in nav-tree order`() {
        val women = womenC1()

        val ordered = orderedC2Candidates(
            navigationTree = navigationTree(women, homeC1(), foodC1()),
            topC1Category = women,
            categoriesByLevel = mapOf(
                C1_LEVEL to listOf(WOMEN_URL_ID),
                C2_LEVEL to listOf(ACCESSORIES_URL_ID, APPAREL_URL_ID),
            ),
        )

        assertThat(ordered.map { it.pathIdentifier })
            .containsExactly(WOMEN_ACCESSORIES_PATH, WOMEN_APPAREL_PATH, WOMEN_FOOTWEAR_PATH)
    }

    @Test
    fun `orderedC2Candidates appends Dynamo-ranked C2s under unmapped C1s after all top-C1 children in rank order`() {
        val women = womenC1()

        val ordered = orderedC2Candidates(
            navigationTree = navigationTree(women, homeC1(), foodC1()),
            topC1Category = women,
            categoriesByLevel = mapOf(
                C1_LEVEL to listOf(WOMEN_URL_ID),
                C2_LEVEL to listOf(ACCESSORIES_URL_ID, CANDLES_URL_ID, SNACKS_URL_ID),
            ),
        )

        assertThat(ordered.map { it.pathIdentifier }).containsExactly(
            WOMEN_ACCESSORIES_PATH,
            WOMEN_APPAREL_PATH,
            WOMEN_FOOTWEAR_PATH,
            HOME_CANDLES_PATH,
            FOOD_SNACKS_PATH,
        )
    }

    @Test
    fun `orderedC2Candidates resolves a C2 urlId shared by several C1s to the top C1 child`() {
        val women = womenC1()

        val ordered = orderedC2Candidates(
            navigationTree = navigationTree(menC1(), women),
            topC1Category = women,
            categoriesByLevel = mapOf(
                C1_LEVEL to listOf(WOMEN_URL_ID),
                C2_LEVEL to listOf(ACCESSORIES_URL_ID),
            ),
        )

        assertThat(ordered.map { it.pathIdentifier })
            .containsExactly(WOMEN_ACCESSORIES_PATH, WOMEN_APPAREL_PATH, WOMEN_FOOTWEAR_PATH)
    }

    @Test
    fun `orderedC2Candidates resolves a shared cross-C1 C2 urlId to a mapped C1 before an unmapped one`() {
        val home = homeC1()

        val ordered = orderedC2Candidates(
            navigationTree = navigationTree(menC1(), home, womenC1()),
            topC1Category = home,
            categoriesByLevel = mapOf(
                C1_LEVEL to listOf(HOME_URL_ID, WOMEN_URL_ID),
                C2_LEVEL to listOf(ACCESSORIES_URL_ID),
            ),
        )

        assertThat(ordered.map { it.pathIdentifier }).containsExactly(
            HOME_CANDLES_PATH,
            HOME_WALL_ART_PATH,
            WOMEN_ACCESSORIES_PATH,
            WOMEN_APPAREL_PATH,
            WOMEN_FOOTWEAR_PATH,
        )
    }

    @Test
    fun `orderedC2Candidates appends children of remaining mapped C1s in C1-rank then nav-tree order`() {
        val women = womenC1()

        val ordered = orderedC2Candidates(
            navigationTree = navigationTree(women, homeC1(), foodC1()),
            topC1Category = women,
            categoriesByLevel = mapOf(C1_LEVEL to listOf(WOMEN_URL_ID, FOOD_URL_ID, HOME_URL_ID)),
        )

        assertThat(ordered.map { it.pathIdentifier }).containsExactly(
            WOMEN_APPAREL_PATH,
            WOMEN_FOOTWEAR_PATH,
            WOMEN_ACCESSORIES_PATH,
            FOOD_SNACKS_PATH,
            FOOD_COFFEE_PATH,
            HOME_CANDLES_PATH,
            HOME_WALL_ART_PATH,
        )
    }

    @Test
    fun `orderedC2Candidates dedupes a cross-C1 ranked C2 against its parent C1 expansion`() {
        val women = womenC1()

        val ordered = orderedC2Candidates(
            navigationTree = navigationTree(women, homeC1(), foodC1()),
            topC1Category = women,
            categoriesByLevel = mapOf(
                C1_LEVEL to listOf(WOMEN_URL_ID, HOME_URL_ID),
                C2_LEVEL to listOf(WALL_ART_URL_ID),
            ),
        )

        assertThat(ordered.map { it.pathIdentifier }).containsExactly(
            WOMEN_APPAREL_PATH,
            WOMEN_FOOTWEAR_PATH,
            WOMEN_ACCESSORIES_PATH,
            HOME_WALL_ART_PATH,
            HOME_CANDLES_PATH,
        )
    }

    @Test
    fun `orderedC2Candidates skips ranked C2 entries missing from the navigation tree`() {
        val women = womenC1()

        val ordered = orderedC2Candidates(
            navigationTree = navigationTree(women, homeC1()),
            topC1Category = women,
            categoriesByLevel = mapOf(
                C1_LEVEL to listOf(WOMEN_URL_ID),
                C2_LEVEL to listOf("Toys", CANDLES_URL_ID),
            ),
        )

        assertThat(ordered.map { it.pathIdentifier }).containsExactly(
            WOMEN_APPAREL_PATH,
            WOMEN_FOOTWEAR_PATH,
            WOMEN_ACCESSORIES_PATH,
            HOME_CANDLES_PATH,
        )
    }

    @Test
    fun `orderedC2Candidates excludes pseudo-nodes from both expansion steps`() {
        val women = womenC1()

        val ordered = orderedC2Candidates(
            navigationTree = navigationTree(women, homeC1()),
            topC1Category = women,
            categoriesByLevel = mapOf(
                C1_LEVEL to listOf(WOMEN_URL_ID, HOME_URL_ID),
                C2_LEVEL to listOf(NEW_ARRIVALS_URL_ID),
            ),
        )

        assertThat(ordered.map { it.pathIdentifier }).containsExactly(
            WOMEN_APPAREL_PATH,
            WOMEN_FOOTWEAR_PATH,
            WOMEN_ACCESSORIES_PATH,
            HOME_CANDLES_PATH,
            HOME_WALL_ART_PATH,
        )
    }

    @Test
    fun `orderedC2Candidates skips ranked C2 entries that name a C1 or C3`() {
        val dresses = category("$WOMEN_APPAREL_PATH|dresses", "Dresses", treeLevel = 3, children = listOf())
        val apparel = c2(WOMEN_APPAREL_PATH, APPAREL_URL_ID, children = listOf(dresses))
        val women = c1(WOMEN_C1_PATH, WOMEN_URL_ID, listOf(apparel))

        val ordered = orderedC2Candidates(
            navigationTree = navigationTree(women, homeC1()),
            topC1Category = women,
            categoriesByLevel = mapOf(
                C1_LEVEL to listOf(WOMEN_URL_ID),
                C2_LEVEL to listOf(HOME_URL_ID, "Dresses"),
            ),
        )

        assertThat(ordered.map { it.pathIdentifier }).containsExactly(WOMEN_APPAREL_PATH)
    }

    @Test
    fun `orderedC2Candidates trims entries, matches them case-insensitively, and ignores blank or duplicate entries`() {
        val women = womenC1()

        val ordered = orderedC2Candidates(
            navigationTree = navigationTree(women, homeC1()),
            topC1Category = women,
            categoriesByLevel = mapOf(
                C1_LEVEL to listOf(" $WOMEN_URL_ID ", "", "  ", WOMEN_URL_ID.uppercase(), " $HOME_URL_ID "),
                C2_LEVEL to listOf(" ${ACCESSORIES_URL_ID.uppercase()} ", "", "  "),
            ),
        )

        assertThat(ordered.map { it.pathIdentifier }).containsExactly(
            WOMEN_ACCESSORIES_PATH,
            WOMEN_APPAREL_PATH,
            WOMEN_FOOTWEAR_PATH,
            HOME_CANDLES_PATH,
            HOME_WALL_ART_PATH,
        )
    }

    private fun navigationTree(vararg c1s: Category): CategoryTree {
        return CategoryTree(
            localeKey = LocaleKey.ENGLISH,
            generalCategories = c1s.toList(),
            personalizedCategoriesProvider = { listOf() },
            name = "test-tree",
        )
    }

    private fun womenC1(): Category {
        return c1(
            pathIdentifier = WOMEN_C1_PATH,
            urlId = WOMEN_URL_ID,
            children = listOf(
                c2(WOMEN_APPAREL_PATH, APPAREL_URL_ID),
                c2(WOMEN_FOOTWEAR_PATH, FOOTWEAR_URL_ID),
                c2(WOMEN_ACCESSORIES_PATH, ACCESSORIES_URL_ID),
            ),
        )
    }

    private fun menC1(): Category {
        return c1(
            pathIdentifier = MEN_C1_PATH,
            urlId = MEN_URL_ID,
            children = listOf(c2(MEN_ACCESSORIES_PATH, ACCESSORIES_URL_ID)),
        )
    }

    private fun homeC1(): Category {
        return c1(
            pathIdentifier = HOME_C1_PATH,
            urlId = HOME_URL_ID,
            children = listOf(
                c2(HOME_CANDLES_PATH, CANDLES_URL_ID),
                c2(HOME_WALL_ART_PATH, WALL_ART_URL_ID),
                c2(HOME_NEW_ARRIVALS_PATH, NEW_ARRIVALS_URL_ID),
            ),
        )
    }

    private fun foodC1(): Category {
        return c1(
            pathIdentifier = FOOD_C1_PATH,
            urlId = FOOD_URL_ID,
            children = listOf(
                c2(FOOD_SNACKS_PATH, SNACKS_URL_ID),
                c2(FOOD_COFFEE_PATH, COFFEE_URL_ID),
            ),
        )
    }

    private fun c1(pathIdentifier: String, urlId: String, children: List<Category>): Category {
        return category(pathIdentifier, urlId, treeLevel = 1, children = children)
    }

    private fun c2(pathIdentifier: String, urlId: String, children: List<Category> = listOf()): Category {
        return category(pathIdentifier, urlId, treeLevel = 2, children = children)
    }

    private fun category(pathIdentifier: String, urlId: String, treeLevel: Int, children: List<Category>): Category {
        return Category(
            pathIdentifier = pathIdentifier,
            name = urlId,
            urlId = urlId,
            treeLevel = treeLevel,
            subCategories = children,
        )
    }
}
