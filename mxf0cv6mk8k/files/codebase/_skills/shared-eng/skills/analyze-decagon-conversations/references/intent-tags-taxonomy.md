# Intent Tags Taxonomy

Source: `ANALYTICS.DECAGON.CONVERSATION` — `ALL_TAGS` column (VARIANT), key `"th_361UCFgm5qJHXNtUm1ZEBk6QhP5"` ("Intents Tags").
Extracted on 2026-04-16 from the last 90 days of data.

Canonical source of truth: [Intent Tags Taxonomy (Notion)](https://www.notion.so/faire/843d582730544a838b7c38239482c29c)

> **Tip:** Users can filter intent tags with ILIKE for natural language matching, e.g., `intent_l0 ILIKE '%return%'` to find all return-related intents.

## How to access in SQL

```sql
ALL_TAGS:"th_361UCFgm5qJHXNtUm1ZEBk6QhP5":tags[0]:name::STRING AS intent_l0,
ALL_TAGS:"th_361UCFgm5qJHXNtUm1ZEBk6QhP5":tags[1]:name::STRING AS intent_l1,
ALL_TAGS:"th_361UCFgm5qJHXNtUm1ZEBk6QhP5":tags[2]:name::STRING AS intent_l2
```

## How to refresh

```sql
SELECT
  ALL_TAGS:"th_361UCFgm5qJHXNtUm1ZEBk6QhP5":tags[0]:name::STRING AS intent_l0,
  ALL_TAGS:"th_361UCFgm5qJHXNtUm1ZEBk6QhP5":tags[1]:name::STRING AS intent_l1,
  COUNT(*) AS conversation_count
FROM ANALYTICS.DECAGON.CONVERSATION
WHERE CREATED_AT >= DATEADD('day', -90, CURRENT_DATE())
  AND ALL_TAGS:"th_361UCFgm5qJHXNtUm1ZEBk6QhP5" IS NOT NULL
GROUP BY 1, 2
ORDER BY intent_l0, intent_l1
```

---

## I need an update on my order status

| L1 Intent                                                              | 90-day Volume |
| ---------------------------------------------------------------------- | ------------- |
| I need an estimated delivery date for my order.                        | 577           |
| I need an update on missing items from my order.                       | 338           |
| I need assistance because the brand is unresponsive about my order.    | 2,052         |
| I need help because my order shows delivered but I did not receive it. | 491           |
| I need help locating an order that is not appearing in my account.     | 726           |
| I need help with an order that appears stalled after shipment.         | 1,320         |
| I need help with an order that was returned to sender.                 | 263           |
| I need my order status updated to delivered.                           | 1,479         |
| I need to know when my order will ship.                                | 4,702         |
| I need to understand why my order is on hold.                          | 1,773         |
| I need tracking details corrected on my order.                         | 121           |
| I need tracking information for my order.                              | 812           |
| Other                                                                  | 724           |

## I need help accessing my account

| L1 Intent                                                                 | 90-day Volume |
| ------------------------------------------------------------------------- | ------------- |
| I need help logging out of my account.                                    | 59            |
| I need help with a broken password reset link.                            | 20            |
| I need help with my login verification code.                              | 214           |
| I need to accept a team invitation to access a brand account.             | 27            |
| I need to access the correct account type.                                | 430           |
| I need to identify the email address linked to my account.                | 135           |
| I need to regain access to my hacked account.                             | 80            |
| I need to regain access to my original account due to duplicate accounts. | 377           |
| I need to reset my password because I forgot it.                          | 452           |
| I need to unlock my account after too many failed login attempts.         | 115           |
| I need to update my login email to sign in.                               | 75            |
| I need to update my verification phone number to sign in.                 | 34            |
| Other                                                                     | 415           |

## I need help managing my product catalog

| L1 Intent                                         | 90-day Volume |
| ------------------------------------------------- | ------------- |
| I need to bulk upload products.                   | 734           |
| I need to configure case sizes and minimums.      | 356           |
| I need to configure product variants and options. | 458           |
| I need to control product market availability.    | 415           |
| I need to enable product testers.                 | 77            |
| I need to manage product images and content.      | 1,051         |
| I need to manage product inventory.               | 566           |
| I need to manage product listing status.          | 1,340         |
| I need to manage product merchandising.           | 586           |
| I need to manage product pricing.                 | 662           |
| I need to set up product preorders.               | 216           |
| I need to sync my catalog via integrations.       | 1,460         |
| Other                                             | 311           |

## I need help placing an order

| L1 Intent                                                         | 90-day Volume |
| ----------------------------------------------------------------- | ------------- |
| I need a promotion applied to my order.                           | 138           |
| I need help adding items to my cart.                              | 453           |
| I need help meeting brand order requirements.                     | 643           |
| I need my first-order discount applied at checkout.               | 233           |
| I need to address brand restrictions that prevent my order.       | 666           |
| I need to create a custom invoice to place an order.              | 357           |
| I need to order out-of-stock items.                               | 241           |
| I need to reorder products.                                       | 143           |
| I need to resolve checkout errors blocking my order.              | 768           |
| I need to resolve payment blocks before checkout.                 | 170           |
| I need to use my net terms at checkout.                           | 16            |
| I need to verify my business information to place my first order. | 534           |
| Other                                                             | 734           |

## I need help with billing

| L1 Intent                                       | 90-day Volume |
| ----------------------------------------------- | ------------- |
| I need help with Insider membership billing.    | 702           |
| I need help with a pending authorization hold.  | 15            |
| I need help with brand invoicing.               | 185           |
| I need help with exclusivity agreement charges. | 6             |
| I need my invoice tax corrected.                | 706           |
| I need my invoice updated for item issues.      | 538           |
| I need my shipping charges corrected.           | 168           |
| I need to change my invoice payment terms.      | 21            |
| I need to dispute an unexpected charge.         | 396           |
| I need to download my order invoices.           | 886           |
| I need to resolve a failed invoice payment.     | 95            |
| I need to update my billing information.        | 201           |
| Other                                           | 209           |

## I need help with commissions

| L1 Intent                                                                      | 90-day Volume |
| ------------------------------------------------------------------------------ | ------------- |
| I need a commission refund for an order where commission was already charged.  | 82            |
| I need a report of commissions paid.                                           | 92            |
| I need a status update on my commission change request.                        | 116           |
| I need commission removed for shipping-only charges.                           | 17            |
| I need help accessing the Request commission change button.                    | 249           |
| I need help correcting commission attribution on orders from external links.   | 76            |
| I need help submitting documentation for my commission request.                | 226           |
| I need the $10 new customer fee removed.                                       | 54            |
| I need to appeal a denied commission change with updated documentation.        | 262           |
| I need to request 0% commission for a lead contacted via my Faire Direct link. | 362           |
| I need to request 0% commission for an existing customer with invoice proof.   | 602           |
| I need to understand how commission is calculated.                             | 231           |
| Other                                                                          | 63            |

## I need help with compliance

| L1 Intent                                                               | 90-day Volume |
| ----------------------------------------------------------------------- | ------------- |
| I need guidance on alcohol compliance.                                  | 7             |
| I need guidance on food product compliance.                             | 22            |
| I need guidance on marketing compliance.                                | 77            |
| I need guidance to comply with California Prop 65 requirements.         | 4             |
| I need help with sales tax compliance.                                  | 130           |
| I need product safety documentation for my products.                    | 53            |
| I need retailer tax-exempt documentation verified.                      | 51            |
| I need to appeal a product removal decision.                            | 192           |
| I need to comply with Germany's LUCID Packaging Act.                    | 31            |
| I need to prove my rights to sell branded products.                     | 114           |
| I need to provide product sourcing documentation to verify my listings. | 83            |
| I need to understand prohibited and restricted product categories.      | 179           |
| Other                                                                   | 79            |

## I need help with customs charges

| L1 Intent                                                                        | 90-day Volume |
| -------------------------------------------------------------------------------- | ------------- |
| I need a credit for customs duties that were billed incorrectly.                 | 199           |
| I need an estimate of import duties before placing my order.                     | 305           |
| I need guidance on compliant customs documentation.                              | 253           |
| I need help clearing my shipment from customs.                                   | 264           |
| I need help selecting the correct HS tariff codes for my products.               | 66            |
| I need instructions to pay customs duties to the carrier.                        | 132           |
| I need support when the retailer refuses to pay customs duties.                  | 197           |
| I need to cancel my order due to high customs duties.                            | 64            |
| I need to provide customs broker information to meet importer requirements.      | 51            |
| I need to resolve duty charges that should be duty-free under a trade agreement. | 80            |
| I need to understand who is responsible for paying customs duties.               | 467           |
| I need to understand why my customs charges are higher than the estimate.        | 507           |
| Other                                                                            | 72            |

## I need help with customs

| L1 Intent                                                                         | 90-day Volume |
| --------------------------------------------------------------------------------- | ------------- |
| I need guidance on import regulatory compliance requirements.                     | 123           |
| I need help resolving a shipment held or returned by customs.                     | 133           |
| I need help with tariff determination for my products.                            | 43            |
| I need to provide required importer identification numbers for customs clearance. | 199           |
| Other                                                                             | 15            |

## I need help with exclusivity agreements

| L1 Intent                                                          | 90-day Volume |
| ------------------------------------------------------------------ | ------------- |
| I need a refund for an exclusivity charge.                         | 31            |
| I need help using my exclusivity credit.                           | 37            |
| I need technical help with exclusivity features.                   | 95            |
| I need to cancel my exclusivity agreement after 30 days.           | 161           |
| I need to cancel my exclusivity agreement within 30 days.          | 102           |
| I need to dispute an unauthorized exclusivity agreement.           | 80            |
| I need to modify the terms of an exclusivity agreement.            | 216           |
| I need to pay an unpaid exclusivity balance to re-enable checkout. | 32            |
| I need to resolve a checkout block caused by exclusivity rules.    | 95            |
| I need to set up an exclusivity agreement with a brand.            | 255           |
| I need to track my exclusivity spend.                              | 85            |
| I need to update location details on my exclusivity agreement.     | 78            |
| Other                                                              | 66            |

## I need help with marketplace agreements

| L1 Intent                                                            | 90-day Volume |
| -------------------------------------------------------------------- | ------------- |
| I need a copy of my Faire agreement.                                 | 63            |
| I need authorization to rebrand products.                            | 83            |
| I need clarification on dropshipping policies.                       | 26            |
| I need guidance on using product images.                             | 78            |
| I need help managing an exclusivity agreement.                       | 24            |
| I need help with pricing policy compliance.                          | 96            |
| I need information about Faire Direct terms.                         | 96            |
| I need information about Insider partnership terms.                  | 128           |
| I need to address product removals due to policy violations.         | 47            |
| I need to confirm whether my product category is permitted on Faire. | 81            |
| I need to manage ordering restrictions by retailer.                  | 99            |
| I need to understand where I'm allowed to resell products.           | 407           |
| Other                                                                | 216           |

## I need help with my account

| L1 Intent                                              | 90-day Volume |
| ------------------------------------------------------ | ------------- |
| I need help with my login.                             | 52            |
| I need to adjust my shop settings.                     | 1,061         |
| I need to change my primary account admin.             | 66            |
| I need to complete my account verification.            | 107           |
| I need to configure my integrations.                   | 78            |
| I need to export my sales data.                        | 324           |
| I need to manage multiple shops under one login.       | 310           |
| I need to manage my Insider membership.                | 548           |
| I need to manage my notification preferences.          | 191           |
| I need to manage my team member access.                | 247           |
| I need to reactivate my account.                       | 209           |
| I need to secure my account after unauthorized access. | 49            |
| Other                                                  | 707           |

## I need help with net terms

| L1 Intent                                                | 90-day Volume |
| -------------------------------------------------------- | ------------- |
| I need a payment plan for overdue net terms invoices.    | 38            |
| I need an extension on a net terms invoice.              | 102           |
| I need my net terms reinstated.                          | 356           |
| I need to apply for net terms.                           | 507           |
| I need to change payment terms on an existing order.     | 139           |
| I need to check my net terms application status.         | 198           |
| I need to find my net terms limit and available balance. | 254           |
| I need to increase my net terms limit.                   | 617           |
| I need to understand how net terms affect my credit.     | 65            |
| I need to understand why my net terms changed.           | 342           |
| I need to use net terms at checkout.                     | 351           |
| I need to verify my net terms invoice due date.          | 161           |
| Other                                                    | 61            |

## I need help with payment terms

| L1 Intent                                                  | 90-day Volume |
| ---------------------------------------------------------- | ------------- |
| I need Net 90 promotional terms.                           | 21            |
| I need an extension on my invoice due date.                | 156           |
| I need help with Faire Pay billing and statements.         | 22            |
| I need help with a payment plan for overdue invoices.      | 78            |
| I need to apply for net terms.                             | 116           |
| I need to change payment terms on an existing order.       | 180           |
| I need to confirm my order's payment terms.                | 471           |
| I need to increase my net terms limit.                     | 116           |
| I need to make a partial payment on an invoice.            | 23            |
| I need to offer net terms to my customers on Faire Direct. | 7             |
| I need to set my default payment option for future orders. | 44            |
| I need to understand why my net terms were changed.        | 126           |
| Other                                                      | 185           |

## I need help with payments

| L1 Intent                                                 | 90-day Volume |
| --------------------------------------------------------- | ------------- |
| I need help with authorization holds on my card.          | 562           |
| I need to apply credits to my invoice.                    | 558           |
| I need to change my invoice due date.                     | 179           |
| I need to change my payment terms.                        | 106           |
| I need to correct taxes on my invoice.                    | 434           |
| I need to dispute incorrect card charges.                 | 1,288         |
| I need to manage a payment plan.                          | 648           |
| I need to pay an overdue invoice.                         | 824           |
| I need to release an order on hold due to payment issues. | 366           |
| I need to resolve a failed payment.                       | 2,730         |
| I need to understand payout deductions.                   | 569           |
| I need to update my payment method.                       | 2,254         |
| Other                                                     | 1,354         |

## I need help with payouts

| L1 Intent                                                                 | 90-day Volume |
| ------------------------------------------------------------------------- | ------------- |
| I need a payment trace for my bank.                                       | 25            |
| I need help reconciling payout reports.                                   | 253           |
| I need my payout initiated for shipped orders not updating in the system. | 1,009         |
| I need to change my payout speed.                                         | 125           |
| I need to know when my payout will be deposited.                          | 471           |
| I need to locate a missing payout for a specific order.                   | 1,063         |
| I need to recover a payout sent to the wrong bank account.                | 45            |
| I need to report unauthorized changes to my payout banking information.   | 17            |
| I need to resolve failed payouts due to invalid bank details.             | 127           |
| I need to set up payouts as a Canadian brand.                             | 159           |
| I need to update my payout bank account information.                      | 415           |
| I need to verify my payout calculation and fees.                          | 569           |
| Other                                                                     | 176           |

## I need help with promotions

| L1 Intent                                                           | 90-day Volume |
| ------------------------------------------------------------------- | ------------- |
| I need help with Faire Direct referral discounts.                   | 347           |
| I need help with Insider free shipping eligibility.                 | 231           |
| I need help with new retailer discount eligibility.                 | 809           |
| I need to advertise my promotion to customers.                      | 672           |
| I need to apply a promotion to an existing order.                   | 192           |
| I need to modify an existing promotion.                             | 181           |
| I need to participate in Faire Market promotions.                   | 413           |
| I need to set up a product-specific promotion.                      | 181           |
| I need to set up a promo code.                                      | 346           |
| I need to set up a shop-wide promotion.                             | 190           |
| I need to troubleshoot a promotion that isn't applying at checkout. | 553           |
| I need to understand how promotions stack.                          | 105           |
| Other                                                               | 567           |

## I need help with returns

| L1 Intent                                            | 90-day Volume |
| ---------------------------------------------------- | ------------- |
| I need a new return shipping label.                  | 242           |
| I need an exception to the return policy.            | 238           |
| I need help starting a return.                       | 815           |
| I need help with my refund after a return.           | 334           |
| I need help with my return pickup.                   | 116           |
| I need information about the return policy.          | 273           |
| I need my return shipping label.                     | 365           |
| I need to check if my items are eligible for return. | 676           |
| I need to exchange items instead of returning.       | 116           |
| I need to return items directly to a brand.          | 115           |
| I need to track the status of my return.             | 135           |
| I need to update my return request.                  | 215           |
| Other                                                | 19            |

## I need help with shipping

| L1 Intent                                                            | 90-day Volume |
| -------------------------------------------------------------------- | ------------- |
| I need guidance on international shipping and customs.               | 780           |
| I need help with shipping charges.                                   | 4,184         |
| I need to change the shipping address on an existing order.          | 1,257         |
| I need to change the shipping method.                                | 1,475         |
| I need to file a shipping insurance claim.                           | 698           |
| I need to know when my order will ship.                              | 988           |
| I need to locate a delayed shipment.                                 | 1,650         |
| I need to report a lost shipment.                                    | 532           |
| I need to reship an order that was returned to sender.               | 1,134         |
| I need to resolve a shipment marked delivered that was not received. | 504           |
| I need to resolve an issue with a shipping label.                    | 1,611         |
| I need to update tracking information.                               | 1,809         |
| Other                                                                | 1,009         |

## I need help with something else

| L1 Intent                                                 | 90-day Volume |
| --------------------------------------------------------- | ------------- |
| I need help finding products on Faire.                    | 277           |
| I need help reaching an unresponsive brand or retailer.   | 104           |
| I need help understanding my performance metrics.         | 144           |
| I need help with POS integrations.                        | 54            |
| I need help with email marketing.                         | 114           |
| I need help with invoices.                                | 31            |
| I need information about Faire programs.                  | 337           |
| I need to contact a brand or retailer on Faire Messenger. | 649           |
| I need to export order data.                              | 81            |
| I need to manage my reviews.                              | 163           |
| I need to manage retailer ordering permissions.           | 90            |
| I need to speak with a support specialist.                | 608           |
| Other                                                     | 151           |

## I need technical support

| L1 Intent                                                       | 90-day Volume |
| --------------------------------------------------------------- | ------------- |
| I need an API key for a custom integration.                     | 383           |
| I need help with Faire Messenger issues.                        | 440           |
| I need help with Shopify integration syncing issues.            | 925           |
| I need help with bulk product upload issues.                    | 105           |
| I need help with incorrect information displayed in my account. | 68            |
| I need help with marketing campaign tool issues.                | 177           |
| I need help with order management issues.                       | 138           |
| I need help with order placement issues.                        | 135           |
| I need help with portal submission issues.                      | 37            |
| I need help with product listing errors.                        | 240           |
| I need help with site functionality issues.                     | 1,387         |
| I need help with third-party integration syncing issues.        | 328           |
| Other                                                           | 17            |

## I need to cancel my order

| L1 Intent                                                        | 90-day Volume |
| ---------------------------------------------------------------- | ------------- |
| I need Faire support to cancel my order.                         | 1,433         |
| I need to cancel a duplicate order.                              | 166           |
| I need to cancel a replacement order.                            | 268           |
| I need to cancel an order awaiting brand approval.               | 788           |
| I need to cancel an order that has already shipped.              | 752           |
| I need to cancel because I ordered the wrong items.              | 174           |
| I need to cancel because my order will arrive after my deadline. | 367           |
| I need to cancel because the brand cannot fulfill my order.      | 560           |
| I need to cancel because the brand is unresponsive.              | 936           |
| I need to cancel due to an incorrect shipping address.           | 45            |
| I need to cancel due to unexpected fees.                         | 87            |
| I need to cancel part of my order.                               | 159           |
| Other                                                            | 311           |

## I need to close my account

| L1 Intent                                                              | 90-day Volume |
| ---------------------------------------------------------------------- | ------------- |
| I need to cancel my Insider membership before closing my account.      | 257           |
| I need to close a duplicate or extra account.                          | 161           |
| I need to close my account because my business is closing.             | 198           |
| I need to close my account but I'm blocked by outstanding obligations. | 75            |
| I need to close my account due to a change in business ownership.      | 25            |
| I need to close my account due to dissatisfaction with the platform.   | 49            |
| I need to close my account to remove stored financial information.     | 11            |
| I need to close my account to reuse my email to register as a brand.   | 162           |
| I need to close one brand while keeping my other brands active.        | 49            |
| I need to deactivate my account.                                       | 782           |
| I need to permanently delete my account and all data.                  | 1,337         |
| I need to temporarily pause my shop instead of closing my account.     | 75            |
| Other                                                                  | 149           |

## I need to dispute an order

| L1 Intent                                                                   | 90-day Volume |
| --------------------------------------------------------------------------- | ------------- |
| I need support to submit a dispute when self-serve options are unavailable. | 83            |
| I need to appeal an order-related performance penalty.                      | 131           |
| I need to dispute a damaged items claim.                                    | 276           |
| I need to dispute a financial deduction taken from my payout.               | 211           |
| I need to dispute a missing items claim.                                    | 541           |
| I need to dispute a replacement order.                                      | 109           |
| I need to dispute an incorrect fulfillment claim.                           | 122           |
| I need to dispute an order cancellation to seek reinstatement.              | 269           |
| I need to dispute an order invoice discrepancy.                             | 93            |
| I need to dispute an undelivered shipment claim.                            | 236           |
| I need to escalate a dispute due to suspected fraud.                        | 37            |
| I need to reverse a previously submitted issue report.                      | 87            |
| Other                                                                       | 31            |

## I need to modify my order

| L1 Intent                                                          | 90-day Volume |
| ------------------------------------------------------------------ | ------------- |
| I need to add items to my order.                                   | 1,579         |
| I need to apply a discount to my order.                            | 474           |
| I need to change item quantities on my order.                      | 436           |
| I need to change the ship date on my order.                        | 755           |
| I need to change the shipping address on my order.                 | 1,121         |
| I need to combine orders into one shipment.                        | 358           |
| I need to correct pricing on my order.                             | 288           |
| I need to create a replacement order for missing or damaged items. | 417           |
| I need to remove items from my order.                              | 724           |
| I need to set up a backorder for out-of-stock items on my order.   | 186           |
| I need to swap an item variant in my order.                        | 310           |
| I need to update shipment information on my order.                 | 874           |
| Other                                                              | 643           |

## I need to report a policy violation

| L1 Intent                                                                  | 90-day Volume |
| -------------------------------------------------------------------------- | ------------- |
| I need to report a product safety issue requiring recall.                  | 8             |
| I need to report a retailer selling on prohibited marketplaces.            | 41            |
| I need to report a review that violates policy.                            | 238           |
| I need to report abusive communications.                                   | 110           |
| I need to report an illegitimate account.                                  | 151           |
| I need to report attempts to circumvent Faire with off-platform purchases. | 52            |
| I need to report intellectual property violations.                         | 178           |
| I need to report persistent fulfillment delays.                            | 44            |
| I need to report phishing attempts.                                        | 60            |
| I need to report pricing misrepresentation.                                | 92            |
| I need to report product labeling violations.                              | 64            |
| I need to report unauthorized resale of another brand's products on Faire. | 96            |
| Other                                                                      | 152           |

## I need to report a problem with items received

| L1 Intent                                                            | 90-day Volume |
| -------------------------------------------------------------------- | ------------- |
| I need an exception to the reporting window.                         | 554           |
| I need help reporting my issue because the order status prevents it. | 922           |
| I need my invoice adjusted for item issues.                          | 481           |
| I need to file a shipping insurance claim.                           | 440           |
| I need to report a problem with a replacement shipment.              | 197           |
| I need to report defective items.                                    | 692           |
| I need to report items that arrived damaged.                         | 2,275         |
| I need to report missing components from an item.                    | 152           |
| I need to report missing items from my order.                        | 3,363         |
| I need to report receiving an incorrect item.                        | 1,423         |
| I need to report receiving unexpected extra items.                   | 145           |
| I need to report that my entire order was not received.              | 1,816         |
| Other                                                                | 469           |

## I need to report item issues

| L1 Intent                                                                  | 90-day Volume |
| -------------------------------------------------------------------------- | ------------- |
| I need help finding where to report item issues.                           | 99            |
| I need to enable issue reporting when my order is not marked as delivered. | 636           |
| I need to file a shipping insurance claim for a lost shipment.             | 234           |
| I need to modify an existing item issue report.                            | 341           |
| I need to report a shipment that was not delivered.                        | 842           |
| I need to report damaged items received.                                   | 2,172         |
| I need to report defective items.                                          | 438           |
| I need to report incorrect items received.                                 | 526           |
| I need to report missing components from a product.                        | 55            |
| I need to report missing items from a delivered package.                   | 1,570         |
| I need to request a replacement for a reported item issue.                 | 233           |
| I need to request an extension to the 14-day reporting window.             | 491           |
| Other                                                                      | 205           |

## I need to return items for a refund

| L1 Intent                                                       | 90-day Volume |
| --------------------------------------------------------------- | ------------- |
| I need a refund due to delayed delivery.                        | 55            |
| I need a refund for fulfillment issues without returning items. | 547           |
| I need a refund for items returned outside of Faire's process.  | 480           |
| I need a refund for shipments that failed during delivery.      | 451           |
| I need a return shipping label for my approved return.          | 278           |
| I need an exception to return non-returnable items.             | 419           |
| I need to cancel a submitted return.                            | 38            |
| I need to return items I ordered in error.                      | 350           |
| I need to return items after the return window has closed.      | 293           |
| I need to return items due to product quality concerns.         | 897           |
| I need to return only part of my order for a refund.            | 335           |
| I need to start a return for my first order with a brand.       | 1,174         |
| Other                                                           | 238           |

## I need to speak with an agent

| L1 Intent                                           | 90-day Volume |
| --------------------------------------------------- | ------------- |
| I need a phone call from an agent.                  | 1,854         |
| I need an agent to reach a vendor.                  | 152           |
| I need an assigned account representative.          | 70            |
| I need an email response from an agent.             | 646           |
| I need customer support contact information.        | 241           |
| I need to chat with a live agent.                   | 1,268         |
| I need to escalate my issue to a supervisor.        | 40            |
| I need to speak with an agent about account access. | 83            |
| I need to speak with an agent about an order issue. | 351           |
| I need to speak with an agent about billing.        | 96            |
| I need to speak with an agent about returns.        | 19            |
| I need to speak with an agent urgently.             | 88            |
| Other                                               | 43            |

## I need to update my account information

| L1 Intent                                        | 90-day Volume |
| ------------------------------------------------ | ------------- |
| I need to transfer account ownership.            | 208           |
| I need to update my account email address.       | 654           |
| I need to update my billing information.         | 425           |
| I need to update my business name.               | 405           |
| I need to update my login credentials.           | 64            |
| I need to update my payout banking information.  | 116           |
| I need to update my phone number.                | 318           |
| I need to update my shipping address.            | 425           |
| I need to update my shipping origin location.    | 95            |
| I need to update my shop page based-in location. | 777           |
| I need to update my tax information.             | 735           |
| I need to update my team member list.            | 136           |
| Other                                            | 626           |

## I need to verify my business account

| L1 Intent                                                                | 90-day Volume |
| ------------------------------------------------------------------------ | ------------- |
| I need help uploading verification documents due to technical issues.    | 710           |
| I need instructions to complete my verification.                         | 2,609         |
| I need to appeal a verification decline.                                 | 504           |
| I need to check the status of my verification.                           | 1,939         |
| I need to correct my store type to complete verification.                | 330           |
| I need to resolve a duplicate account preventing verification.           | 716           |
| I need to resolve an order hold caused by verification.                  | 1,144         |
| I need to resolve eligibility issues preventing verification.            | 421           |
| I need to submit documents to verify a brick-and-mortar store.           | 1,377         |
| I need to submit documents to verify a pop-up or social seller business. | 1,147         |
| I need to submit documents to verify an online store.                    | 2,235         |
| I need to submit tax documentation for verification.                     | 984           |
| Other                                                                    | 161           |

## No user response

No L1 sub-intents. Volume: 416.

## Other

Catch-all. Volume: 1.
