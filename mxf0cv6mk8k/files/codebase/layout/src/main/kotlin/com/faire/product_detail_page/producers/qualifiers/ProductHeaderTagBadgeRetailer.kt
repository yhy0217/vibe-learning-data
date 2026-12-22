package com.faire.product_detail_page.producers.qualifiers

import jakarta.inject.Qualifier

/**
 * Qualifies the `Retailer?` snapshot already loaded with product and brand in
 * `ProductPromoMessagesResponseFetcher`'s replica transaction.
 *
 * Flattening `ExclusivityAgreementStateProducerGraph` into `ProductHeaderTagBadgesProducerGraph`
 * also produces an unqualified `Retailer?` via `RetailerProducer` then `LayoutRetailerToRetailerProducer`.
 * That later read is the same retailer token, but a different snapshot. Promo and Insider badge
 * producers consume this qualifier so they stay internally consistent with the rest of
 * `/product-promo-messages`.
 *
 * Dropping the qualifier without extracting a header-badge frontend of the exclusivity graph
 * (one that takes `LayoutRetailer` / `Retailer` as runtime inputs and omits those producers)
 * makes KSP see two unqualified `Retailer?` sources.
 */
@Qualifier
@Retention(AnnotationRetention.RUNTIME)
@Target(AnnotationTarget.VALUE_PARAMETER)
annotation class ProductHeaderTagBadgeRetailer
