# PDP promo and shipping behavior

## What retailers see

- The promo response assembles volume pricing, Insider, Faire Source, eligible native exclusivity, brand or market
  promos, guaranteed free shipping, and other shipping/duties messages. The PDP banner filter and shipping/returns
  section shape those messages for display. A brand promo modal is available only when one collection explains
  the displayed discount.
- The above-the-fold redesign replaces several banners with header tags and shipping rows. Its direct promo banner
  list retains Insider and Faire Source; it does not supply the replaced volume pricing, exclusivity, brand or
  market promo, guaranteed-free-shipping, or shipping/duties messages. Do not rely on that list to populate the new
  tags, shipping rows, or the guaranteed-free-shipping suffix on the ships-from line.
- Logged-out viewers do not receive retailer-specific benefits or redesign suppression. A brand or market promo
  can still appear.

## Insider, shipping, and Faire Source

- An active Insider receives an Insider label unless the trial onboarding banner takes its place. The trial
  banner requires `INSIDER_NUX_XP_260508`, enrollment on or after the launch, and trial days remaining.
  The ordinary Insider upsell banner and member label do not appear together.
- The regular Insider banner can suppress competing shipping and duties messages and brand-promo free shipping;
  the promo-style Insider label does not apply the regular banner's suppression. Its enrollment link uses
  `FAIRE_SOURCE_PDP` for a Faire Source brand for that retailer and `PDP` otherwise.
- A guaranteed-free-shipping threshold appears only without a competing free-shipping message or Faire-funded
  free-shipping promo, if the guaranteed threshold beats the brand-promo thresholds and Insider dedup does not
  suppress it. With dedup enabled for that comparison, guaranteed free shipping does not beat Insider on PDP,
  even at a lower minimum. `EXCLUDE_GFS_FROM_FREE_SHIPPING_DEDUP_261020` permits the two to coexist in messaging;
  it does not change checkout's applied shipping reason or the other promo-versus-Insider comparisons.
- The Faire Source banner requires both brand and retailer eligibility. The legacy banner is suppressed when
  `FAIRE_SOURCE_PRODUCT_PAGE_BANNER_CONDUCTOR_260325` hands the surface to Conductor.

## Exclusivity and margin

- Exclusivity depends on the retailer/brand pair, not the product. With exclusivity enabled, web uses info text
  (`EXCLUSIVITY_AVAILABLE` or `EXCLUSIVITY_ACTIVE`), not a promo banner. Native control can show the
  `EXCLUSIVITY_PROMO_BANNER` unless `PDP_EXCLUSIVITY_SHIPPING_ROW_261022` closes that slot; the above-the-fold
  redesign already suppresses the direct banner. Without the redesign there is no exclusivity shipping row.
  A resolved exclusivity message can affect Insider's position when no first-order benefit exists.
- The monolith and Layout may return a margin flag for a published selected option on logged-in retailer web, never native.
  The option must not be excluded and its geo-specific margin, using the active product-level brand promo, must
  beat the PDP breadcrumb C3/market median by at least five percentage points. On live reads, the backend records
  `GOOD_MARGIN_FLAG_XP_261130` assignment in both arms only after the other eligibility checks pass. Only
  treatment receives the flag; clients render it when present and do not assign the experiment. Missing inputs
  leave the field unset; invalid or nonpublic option tokens must not reveal option membership through rejection.
  Dark reads return the flag only for eligible treatment retailers and do not record assignment or eligibility.
