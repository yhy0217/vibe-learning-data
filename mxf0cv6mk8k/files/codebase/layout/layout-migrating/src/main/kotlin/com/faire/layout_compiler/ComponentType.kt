package com.faire.layout_compiler

enum class ComponentType {
    /**
     * This should not be used
     */
    TYPE_UNKNOWN,
    /**
     * https://www.notion.so/faire/Logged-in-homepage-fbd0e84c89ca46e0b69c04aeff33bd01#f2024139b77c4275b0e2f29ab6184987
     * This is one of the simplest elements, it's just a carousel of small brand tiles.
     */
    SMALL_MAKER_TILE_CAROUSEL,
    /**
     * https://www.notion.so/faire/Logged-in-homepage-fbd0e84c89ca46e0b69c04aeff33bd01#bed5d35bf50c440ca788c04ac72df98d
     * This should be one of the more versatile elements.
     */
    IN_PAGE_IMAGE,
    /**
     * https://www.notion.so/faire/Logged-in-homepage-fbd0e84c89ca46e0b69c04aeff33bd01#030ccfe44f1f414c9a2e9ed4c805f8d0
     * This element looks very similar to the brand carousel but contains flash sales instead.
     */
    SMALL_FLASH_SALE_CAROUSEL,
    /**
     * https://www.notion.so/faire/Apparel-C1-Homepage-9e8a310df46d40a9bb54d7124ad3b4cf
     * https://www.figma.com/file/vRIxmI7iQ25PCxiuX4uJCO/Apparel-C1-Homepage?node-id=235%3A3653
     * Element for displaying a products carousel that has tiles similar/same to products-first-cat-nav
     */
    PRODUCT_TILE_CAROUSEL,
    /**
     * https://www.notion.so/faire/Apparel-C1-Homepage-9e8a310df46d40a9bb54d7124ad3b4cf
     * https://www.notion.so/faire/Treatment-bucket-details-881964f845f94ee5bdea9293e4c73857#c9c93c9a37d94d82b8d88eda0a913255
     * Carousel of categories with smaller tiles
     */
    SMALL_CATEGORY_TILE,
    /**
     * A grid of product tiles list for cat-nav or browse page. This type is NOT supported by client and is
     * for INTERNAL usage ONLY.
     */
    PRODUCT_TILE_GRID,
    /**
     * https://www.figma.com/file/hfScsfxitzaGgIpMlCAYI5/MPP-Marketplace?node-id=1686%3A27609
     * Mid price point plus marketplace page title on c3 category page and search page,
     * it shows up when MPP+ filter is applied.
     */
    MID_PRICE_POINT_PLUS_PAGE_TITLE,
    /**
     * https://www.figma.com/file/byIl3UHFCP7cdPTN3zJ8Mw/Evergreen-Preorder-Visibility?node-id=1278%3A14961
     */
    LARGE_PRODUCT_GRID,
    /**
     * https://www.notion.so/faire/BE-Scoping-f3a2e3857db4473b9029c7dd613d16c2#ada779a95c3d4e2a8b935038c5d69441
     */
    HIGHLIGHTED_PRODUCTS_CAROUSEL,
    /**
     * https://www.figma.com/file/hfScsfxitzaGgIpMlCAYI5/MPP-Marketplace?node-id=3129%3A37122
     * A simple banner with only one mainText and one descriptionText
     * The browse pod took over this text banner and modified it to this format.
     * https://www.figma.com/file/acGGYdQ1JMiFe0KY1ZLgDG/Special-Occasions?type=design&node-id=5957-103188&mode=dev
     */
    SIMPLE_TEXT_BANNER,
    /**
     * Represents a collection of LeanProductWithBrandTile, i.e. a product tile with a brand section on the bottom.
     * https://www.figma.com/file/AeF21BMh8kVZAT1n58GpfQ/FFWv2-%E2%80%93--Retailer-Handoff?node-id=2510%3A36232
     * Note that some clients might prefer to render this as a LeanProductTile to avoid clutter.
     */
    LEAN_PRODUCT_WITH_BRAND_TILE_CAROUSEL,
    /**
     * Filter pills for a corresponding search keyword
     * https://www.figma.com/file/Qz0NDlHgvUMIckhIjNXE30/Explore-Pages-Design-
     *,
     */
    SEARCH_FILTER_PILLS,
    /**
     * Used to render a carousel of testimonials.
     * https://www.figma.com/file/Qz0NDlHgvUMIckhIjNXE30/Explore-Pages-Design-
     *,
     */
    TESTIMONIAL_CAROUSEL,
    /**
     * This is a carousel type that will show brands that a retailer can sample.
     * Part of the SAMPLES product area
     * https://www.figma.com/file/Etra91XngZRaM21UG4lX5L/Food-%26-Beverage-Samples?node-id=4635%3A95198&t=jfuVEXdF4qiy1zOz-0
     */
    SAMPLE_REQUEST_CAROUSEL,
    /**
     * Used to show products that a retailer sampled.
     * Part of the SAMPLES product area
     * https://www.figma.com/file/Etra91XngZRaM21UG4lX5L/Food-%26-Beverage-Samples?node-id=5297%3A117161&t=Ik9UVigAz911gQ6H-0
     */
    BUY_FROM_SAMPLES_CAROUSEL,
    /**
     * A vertically expandable product grid for the shopping loops project.
     * https://www.figma.com/file/LSlw27H95cN8QgKmAJpke5/Shopping-loops-on-PDP?node-id=3684%3A133066&t=4Wl9ltHaUYTUbvjR-0
     */
    VERTICALLY_EXPANDABLE_PRODUCT_GRID,
    /**
     * This element is a no op placeholder. Clients should not render anything when they encounter this
     * type. However, they should still respect the layoutElementDataAssignSettingsOnClientView field. This allows us to
     * do correct bucketing on experiments that remove or add elements to a particular layout.
     */
    NO_OP_LAYOUT_ELEMENT,
    /**
     * Used to display the most popular brands in a region on logged out suppliers pages
     * https://www.notion.so/faire/New-page-type-Brand-results-pages-dbef9fff47054ae0bf45aed259ffe0e7?pvs=4#2c833bc37d6b4fdf9dee6a913df891ac
     */
    MOST_POPULAR_BRANDS,
    /**
     * use to display category banner
     */
    COMMUNITY_CATEGORY_BANNER,
    /**
     * https://www.figma.com/file/ThPbgnU0IA0MbDDVpFsxPf/Warehouse-Sale?node-id=4526-10676&t=exoKgLV3BVpS8X3Q-4
     * This element looks very similar to the SMALL_FLASH_SALE_CAROUSEL, tweaked for seasonal warehouse sale
     */
    WAREHOUSE_SALE_CAROUSEL,
    /**
     * https://www.figma.com/file/mVJQw4r8Oj2RMIDynzcigE/%E2%98%80%EF%B8%8F-Faire-Summer-Market-2023?type=design&node-id=3095-74557&t=fjtAO3GqQycadNLQ-0
     * This element is for mobile to create custom formatted hero homepage banners for Markets
     */
    FAIRE_MARKETS_HERO_BANNER,
    /**
     * Used to display various marketing banners, example: Stock up for Holidays banner from homepage
     * https://www.figma.com/file/acGGYdQ1JMiFe0KY1ZLgDG/Special-Occasions?type=design&node-id=5476-90057&mode=dev
     */
    MARKETING_BANNER,
    /**
     * Used to display the full width image header, example: holiday shop page image header
     * https://www.figma.com/file/acGGYdQ1JMiFe0KY1ZLgDG/Special-Occasions?type=design&node-id=5476-88749&mode=dev
     */
    FULL_WIDTH_IMAGE_BANNER,
    /**
     * Used to display Avatar Carousel
     *,
     * https://www.figma.com/file/gzAnBXkVaDKZZ1vYrm3iHm/2023-Q3-Quality-Issues-Support-SEO?type=design&node-id=268-20538&mode=design&t=SMhTvpuzKikfYO31-0
     */
    AVATAR_CAROUSEL,
    /**
     * Used to display Avatar Carousel And Avatar Grid on MWeb
     *,
     * https://www.figma.com/file/gzAnBXkVaDKZZ1vYrm3iHm/2023-Q3-Quality-Issues-Support-SEO?type=design&node-id=268-20538&mode=design&t=SMhTvpuzKikfYO31-0
     */
    AVATAR_CAROUSEL_WITH_GRID,
    /**
     * Used to display the multi image header, example: holiday shop page image header
     * https://www.figma.com/file/52DuPaecpzwgu59Z2ebvSZ/Special-Occasions---V2?type=design&node-id=6152-67247&mode=design&t=7VfCpCf5hjQrueNy-0
     */
    MULTI_IMAGE_TITLE_BANNER,
    /**
     * Used to display a single button
     */
    BUTTON,
    /**
     * A breadcrumb list or placeholder for breadcrumb position.
     */
    BREADCRUMB,
    /**
     * Grid for category tiles, with extra padding on the top. Example: browse landing page for you grid
     */
    CATEGORY_TILE_GRID,
    /**
     * Category navigation carousel tiles for logged-out category page top C3-in-C1 surface.
     */
    CATEGORY_NAV_TILE_CAROUSEL,
    /**
     * Mobile visual navigation carousel with image tiles for category browsing.
     */
    MOBILE_VISUAL_NAV_CAROUSEL,
    /**
     * A banner for brand reviews on the home page
     * https://www.figma.com/design/huEPQLqODTdhFdQs67jBQy/Reviews-revamp?node-id=3734-11917&node-type=section&t=P12HgOl21XrFoTUi-0
     */
    BRAND_REVIEW_BANNER,
    /**
     * A header component for the brand mini shop on the product page
     */
    PRODUCT_PAGE_MINI_SHOP_HEADER,
    /**
     * Used to show similar products at the top of the logged out product page
     * https://www.figma.com/design/rknRLAsKcyA3FUOLlgQTuN/Product-pages-and-Google-Shopping?node-id=82-44954&p=f&t=rak0ueEVGiI6h2fJ-0
     */
    PRODUCT_PAGE_HEADER_CAROUSEL,
    /**
     * A carousel component that hosts 2 rows of \[ImageFanTile\]s
     * https://www.figma.com/design/0350Ly5gqCrvph3ng9Uei9/Visual-Nav-Whiteboard?node-id=2853-291436&t=hmT6LSBb1Jr2z71K-4
     */
    TWO_ROW_IMAGE_FAN_TILE_CAROUSEL,
    /**
     * used for rendering the grow with Faire homepage banner
     * https://www.figma.com/design/znoa0LanYjcmBzokrInq40/GWF---Holiday-Spend-Challenge?node-id=9578-117427&t=z6ar4vp3cXaQUlnC-4
     */
    GROW_WITH_FAIRE_HOMEPAGE_BANNER,
    /**
     * A grid of brand tiles list for cat-nav or browse page. This type is NOT supported by client and is
     * for INTERNAL usage ONLY.
     */
    BRAND_TILE_GRID,
    /**
     * A client driven component for product attributes
     */
    PRODUCT_ATTRIBUTES,
    /**
     * A header component for Faire Source mini shop headers.
     * This type is NOT supported by client and is for INTERNAL usage ONLY.
     */
    FAIRE_SOURCE_MINI_SHOP_HEADER,

    /**
     * An upsell banner displayed on Insider shopping page (brand first category page) to advertise
     * Insider membership benefits.
     * https://www.figma.com/design/vJMsvebCQwEETikKg3TCQw/Waived-thresholds-for-new-retailers?node-id=8377-125575&m=dev
     */
    INSIDER_SHOPPING_PAGE_UPSELL_BANNER,

    /**
     * The Faire Market announcement banner on the web All Brands category page.
     */
    MARKET_ANNOUNCEMENT_BANNER,
}
