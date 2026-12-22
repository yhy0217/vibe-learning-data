package com.faire.layout.category_page

import com.faire.layout_compiler.ComponentRecommender
import com.faire.layout_compiler.page_template.RecommenderSource

/**
 * Built per-request from whichever ordered recommender class names
 * [CategoryPageLayoutCompiler.getOrderedRecommenderClassNames] resolved for that request (algotorial
 * override, dynamic ranking-key config, or the static fallback).
 */
internal class CategoryPageRecommenderSource(
    recommenderClassNames: List<String>,
    recommenderByClassName: Map<String?, ComponentRecommender<*, *>>,
) : RecommenderSource() {
    val all = dynamicSource(
        recommenderClassNames
            .mapNotNull { name -> recommenderByClassName[name]?.let { it::class } }
            // getOrderedRecommenderClassNames can repeat names for platform variants (e.g. one slot per
            // platform), and RecommenderDataProducer consumes one queued data item per repeated slot. This
            // page template has a single componentGroup, and SourceComponentMap.create expands every
            // occurrence of a KClass to that recommender's full producer output, so a repeated name would
            // render its output once per repeated slot instead of once.
            .distinct(),
    )
}
