# Scenario data inference

Use this reference in Step 3 to map what a scenario step describes to the data it requires. It
covers common cases, not every surface, and the client and backend source from Step 2 win when
they disagree with it. For anything not listed, ask: who is acting, must they be
logged in, and what must already exist for the step to succeed?

## Actor

| Scenario wording                                                                                | Actor                                               |
| ----------------------------------------------------------------------------------------------- | --------------------------------------------------- |
| Shopping, browsing personalized feeds ("ideas for you", "recommended"), cart, checkout, reorder | Logged-in retailer                                  |
| Brand portal, managing products, accepting or shipping orders, brand analytics, promotions      | Logged-in brand                                     |
| Logged-out landing pages, public brand or product pages, signup                                 | No account (no seeding)                             |
| Messaging between a retailer and a brand                                                        | Both, with an existing relationship or conversation |

## Required data by action

| Step action                                               | Required data                                                                                |
| --------------------------------------------------------- | -------------------------------------------------------------------------------------------- |
| See a logged-in retailer homepage or personalized section | Retailer account                                                                             |
| Click or view a product                                   | At least one brand with active products visible to the retailer                              |
| Add to cart                                               | Retailer account; brand with orderable products                                              |
| Place an order or check out                               | Retailer with a valid payment method and shipping address; brand with orderable products     |
| Pay with terms ("NET60", "pay later")                     | Retailer with those payment terms                                                            |
| Use Insider perks (free shipping, Insider pricing)        | Retailer with active Insider membership                                                      |
| View, track, or cancel an existing order                  | Retailer and brand with an order in the stated state (default `NEW`)                         |
| Report damaged, missing, or never-arrived items           | A `DELIVERED` order between the retailer and brand                                           |
| Reorder                                                   | A past `DELIVERED` order with that brand; its products still orderable and in stock after it |
| Add an item from a past order to the cart again           | That order, and the item still orderable after it with stock for the quantity added          |
| Brand accepts, processes, or ships an order               | Brand account and an order in the preceding state                                            |
| Brand edits or publishes products                         | Brand account, with products when the step edits existing ones                               |
| Reply to a message                                        | Existing conversation between the retailer and brand                                         |
| Apply a flash sale or brand promotion                     | The sale or promotion, plus the brand and products it covers                                 |
| Use a retailer's connected POS (POS sync, POS ordering)   | Existing catalog retailer with a live link of the named POS type (reuse only)                |
| Pick or filter by a brand's customers                     | Each retailer shown is a customer in the brand's CRM list, linked to that retailer           |

A customer list or filter can hide entries with no retailer link. For example, the brand Orders
`CustomerNameFilter` (`Faire/frontend` `c95385b`) reads `POST /api/crm/brands/brand-customers`
and drops entries without `retailer_token`. Request that CRM membership and link as its own
requirement: orders and uploaded `brandCustomers` contacts do not imply it, and these repos do
not show automatic linking. A scenario that only reads the Orders list needs no CRM requirement.

## Traits from explicit wording

Carry these into the seeding request only when the scenario states them:

- Country or locale ("Canadian retailer", "UK brand") and the matching currency.
- Payment terms, Insider state, verification state, store or business type.
- Quantities ("three products", "two orders") and order states ("a shipped order").

## What not to infer

- How the tester finds a page, product, or section, unless finding it requires seeded data. When
  a step already says to search, supply the query as an input (SKILL.md Step 3) instead of adding
  navigation steps.
- Data the scenario creates itself. If a step says "place an order", seed what is needed to place
  it, not the order.
- Extra accounts, products, or traits "just in case".
