package com.faire.layout.category_page.global_layout_recommenders.logged_out

import com.faire.category.CategoryPathIdentifiers.BEAUTY_PATH_IDENTIFIER
import com.faire.category.CategoryPathIdentifiers.BOOKS_PATH_IDENTIFIER
import com.faire.category.CategoryPathIdentifiers.FOOD_BEVERAGE_PATH_IDENTIFIER
import com.faire.category.CategoryPathIdentifiers.HOME_LIVING_PATH_IDENTIFIER
import com.faire.category.CategoryPathIdentifiers.JEWELRY_PATH_IDENTIFIER
import com.faire.category.CategoryPathIdentifiers.KIDS_BABY_PATH_IDENTIFIER
import com.faire.category.CategoryPathIdentifiers.MEN_PATH_IDENTIFIER
import com.faire.category.CategoryPathIdentifiers.PAPER_NOVELTY_PATH_IDENTIFIER
import com.faire.category.CategoryPathIdentifiers.PET_PATH_IDENTIFIER
import com.faire.category.CategoryPathIdentifiers.WOMEN_PATH_IDENTIFIER

/**
 * Non-image C1 banner/SEO data that isn't sourced from the DB (unlike the banner/SEO images
 * themselves, which come from category DB images tagged c1_banner_mobile_image /
 * c1_banner_desktop_image / c1_seo_image; see [LoggedOutCategoryPageHeroBannerRecommender]
 * and [SEOBlockGlobalRecommender]).
 */
object LoggedOutC1BannerMapping {
    const val DEFAULT_SEO_MAIN_TEXT = "layout.category_page.logged_out.seo_block.c1.default"

    val C1_BACKGROUND_COLOR_MAPPING = mapOf(
        BEAUTY_PATH_IDENTIFIER to "#41252A",
        BOOKS_PATH_IDENTIFIER to "#175e49",
        FOOD_BEVERAGE_PATH_IDENTIFIER to "#595604",
        HOME_LIVING_PATH_IDENTIFIER to "#AB5528",
        JEWELRY_PATH_IDENTIFIER to "#41252A",
        KIDS_BABY_PATH_IDENTIFIER to "#41252A",
        MEN_PATH_IDENTIFIER to "#595604",
        PAPER_NOVELTY_PATH_IDENTIFIER to "#083114",
        WOMEN_PATH_IDENTIFIER to "#41252A",
        PET_PATH_IDENTIFIER to "#083114",
    )

    val SEO_MAIN_TEXT_MAPPING = mapOf(
        FOOD_BEVERAGE_PATH_IDENTIFIER to "layout.category_page.logged_out.seo_block.c1.food_drink",
        BEAUTY_PATH_IDENTIFIER to "layout.category_page.logged_out.seo_block.c1.beauty_wellness",
        BOOKS_PATH_IDENTIFIER to DEFAULT_SEO_MAIN_TEXT,
        WOMEN_PATH_IDENTIFIER to "layout.category_page.logged_out.seo_block.c1.women",
        HOME_LIVING_PATH_IDENTIFIER to "layout.category_page.logged_out.seo_block.c1.home_decor",
        JEWELRY_PATH_IDENTIFIER to "layout.category_page.logged_out.seo_block.c1.jewelry",
        PAPER_NOVELTY_PATH_IDENTIFIER to "layout.category_page.logged_out.seo_block.c1.paper_novelty",
        MEN_PATH_IDENTIFIER to "layout.category_page.logged_out.seo_block.c1.men",
        KIDS_BABY_PATH_IDENTIFIER to "layout.category_page.logged_out.seo_block.c1.kids_baby",
        PET_PATH_IDENTIFIER to "layout.category_page.logged_out.seo_block.c1.pets",
    )
}
