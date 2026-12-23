# Surface classification

Used by `sdui-pr-visualization` to split changed files into one visualizer
invocation per surface.

Classify only the changed file's **repository-relative**
path as returned by `gh pr diff` / the PR files API. Never classify an absolute
sandbox path: strip any workspace prefix (such as `/home/<user>/backend/`)
before matching. Normalize the repository-relative path to lowercase and
include its file name, then apply the first explicit match:

1. `brandpagesearchsuggestions`, `brand_page_search_suggestions`, or a
   `/brand_page_search_suggestions/` segment → brand-page search suggestions
2. `searchsuggestions`, `search_suggestions`, or a `/search_suggestions/`
   segment → search suggestions
3. `brandpage`, `brand_page`, or a `/brand/` segment → brand page
4. `cartpage`, `cart_page`, or a `/cart/` or `/carts/` segment → cart
5. `pdp`, `productdetail`, `product_detail`, `productpage`, or `product_page`
   → PDP
6. `homepage`, `home_page`, `homefeed`, `home_feed`, or a `/home/` segment
   → home feed
7. `browsepage`, `browse_page`, `categorypage`, `category_page`, or a
   `/browse/` or `/category/` segment → browse

Only when none of those explicit signals match, treat a `/product/` package
segment as PDP. Thus `/product/feed/` is PDP unless another explicit signal
(such as `BrandPage`) matched first; bare `/feed/` is not a home-feed signal.
Generic words in a class name such as `Products`,
`ProductGrid`, `ProductCarousel`, `CompleteYourCart`, or `AddToCart` are
content or actions, not surface signals. The same is true for `Browser` and
content names such as `CategoryCarousel`; only the browse/category signals
listed above identify that surface. When a path matches several explicit
surfaces, use the first match in the order above. When you cannot assign a file
confidently, do **not** bundle unrelated ambiguous files. Invoke Path B
separately for each ambiguous visual primary entry point (each changed
recommender, producer, graph, fetcher, factory, builder, provider, or
converter), passing one primary file per invocation so Sibling context can find
that entry point's own source group and adjacent chrome. Supporting
proto/helper files that belong to one primary may follow that primary; never
combine two ambiguous primary files into one invocation.
