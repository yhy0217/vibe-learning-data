package com.faire.layout.category_page.grid

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.category_page.grid.qualifiers.CategoryPageGridPageSize
import com.faire.layout_compiler.producers.BaseLayoutCompilerSubgraph
import com.faire.layout_compiler.producers.LayoutCompilerExecutor
import com.faire.layout_compiler.producers.ViewLayoutProducerGraph
import com.faire.producers.api.Dependency
import com.faire.producers.api.ProducerGraph

@ProducerGraph
@TagProductArea(ProductArea.RETAILER_LAYOUT_ELEMENTS)
@LayoutCompilerExecutor
@Dependency(BaseLayoutCompilerSubgraph::class)
@Dependency(CategoryPageCatNavSearchInputProducer::class)
@Dependency(CategoryPageProductsCatNavSearchProducer::class)
@Dependency(CategoryPageBrandsCatNavSearchProducer::class)
@Dependency(CategoryPageGridPageSizeProducer::class, CategoryPageGridPageSize::class)
@Dependency(CategoryPageProductGridProducerRecommender::class)
@Dependency(CategoryPageEmptyGridProducerRecommender::class)
internal interface CatNavProductGridViewLayoutProducerGraph : ViewLayoutProducerGraph
