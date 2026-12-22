# Preorder date resolution

How we decide the ship window and order deadline of a Shopify product option that is imported to Faire as a preorder.

## Why

- A preorder on Faire needs a **ship window**: when it ships. Faire can't publish a preorder without one.
- It can also have an **order deadline**: the last day retailers can order it.
- Shopify has no standard preorder fields. Brands put dates in selling plans, tags, option values, titles and more.
- We read those dates so brands don't have to enter them again on Faire.
- With no usable date, we use a default ship window the brand chose, or ask the brand to review the product.
- Reading is strict on purpose: a wrong ship date is worse than none.

## Where dates are read from

Sources in precedence order (`PreorderDateSource`). The first source with a usable ship window wins.

1. Selling plan exact fulfillment time (structured, no text parsing)
2. Product tags
3. Variant option values
4. Product title
5. Product description
6. Selling plan name
7. Theme template suffix

Every source except the first is read as text by `PreorderTextDateParser`.

## Which date phrases are eligible

A date in the text is used only when all of these hold. See the `PreorderTextDateParser.parse` KDoc for examples.

- It matches one of the supported date patterns (next section).
- A date keyword comes right before it, with at most 3 words in between.
  - Date keywords are words like "ships" or "order by". Faire sets defaults for each language.
  - The brand's own preorder keywords, such as "pre-order", also count as ship date keywords.
  - Keywords from every language are used together, because we don't know the language of the text.
- The closest keyword decides what the date is. A tie goes to the deadline.
  - A ship date keyword gives a ship window.
  - An order deadline keyword gives a deadline: the last day of the date.
- Keywords are matched ignoring case, accents and punctuation.
- One field gives at most one ship window and one deadline. Two different ones cancel each other out.

| Text                              | Result                             |
| --------------------------------- | ---------------------------------- |
| `Pre-order now, ships March 2027` | Ship window March 1–31, 2027       |
| `Order by Jan 1, 2027`            | Order deadline Jan 1, 2027         |
| `March 2027`                      | Not used: no keyword               |
| `Ships March 2027 or April 2027`  | Not used: two different ship dates |

Every date found but not used is logged with a reason (`PreorderDateSkipReason`), so the rules can be loosened later.

## Which date patterns are supported

- The patterns are the `DatePatternMatcher` implementations in `pattern/`.
- They are tried in the order listed in `PreorderTextDateCandidateFinder`. The first one that matches decides the date.
- Each matcher's KDoc covers its edge cases.

| Pattern                  | Example                                  | Matcher                                     |
| ------------------------ | ---------------------------------------- | ------------------------------------------- |
| Range of two dates       | `March to April`, `Jan 1 - Jan 15`       | `DateRangePatternMatcher`                   |
| Part of a month          | `mid-March 2027`, `2nd week of December` | `RangesInMonthPatternMatcher`               |
| Week of a day            | `week of May 12`                         | `WeekOfDayPatternMatcher`                   |
| Day, month name, year    | `1 March 2027`                           | `DayMonthYearPatternMatcher`                |
| Month name, day, year    | `March 1, 2027`                          | `MonthDayYearPatternMatcher`                |
| Year, month, day         | `2027-03-01`                             | `YearMonthDayPatternMatcher`                |
| Month name, year         | `March 2027`                             | `MonthYearPatternMatcher`                   |
| Numeric, four-digit year | `03/04/2027`                             | `NumericDayMonthYearPatternMatcher`         |
| Numeric, two-digit year  | `1/20/26`                                | `NumericDayMonthTwoDigitYearPatternMatcher` |
| Month name, day, no year | `Dec 5`                                  | `MonthDayWithoutYearPatternMatcher`         |
| Day, month name, no year | `5 Dec`                                  | `DayMonthWithoutYearPatternMatcher`         |
| Month name only          | `Ships in March`                         | `MonthWithoutYearPatternMatcher`            |

A few rules shared by the patterns:

- Month names, parts of a month and range words are recognized in several languages, listed next to each matcher.
- Numeric dates follow the brand's numeric date order: whether 03/04 means March 4 or April 3.
  - It comes from the brand's country, then its shop language, and is month first when neither says.
- A year must be between last year and ten years from today.
- A date without a year gets the most likely year (`MissingYearDateResolver`).

## How we decide which dates to use

Each product option is resolved by `ShopifyPreorderDateResolver`. Two brand settings come into play:

- **Missing ship window handling**: what to do when no ship window is found.
  - Import the product as a draft, or
  - use a default ship window that starts a set number of days after the product becomes a preorder.
- **Order deadline rule**: no deadline, the ship window start, or a set number of days before it.

```mermaid
flowchart TD
    start([Product option]) --> read[Read ship windows and order deadlines from every source]
    read --> pick{Highest precedence ship window that has not ended and ends within 2 years?}

    pick -- Yes --> window[Use it, starting no earlier than today]
    pick -- No --> hasFaire{Option already has preorder dates on Faire?}
    hasFaire -- Yes --> keep([Keep the Faire preorder dates])
    hasFaire -- No --> fallback{Brand's missing ship window handling}
    fallback -- Import as draft --> reviewNoWindow([Brand review: no future ship window])
    fallback -- Not configured --> reviewNoFallback([Brand review: fallback not configured])
    fallback -- Default ship window --> defaultWindow[Use the brand's default ship window]

    window --> deadline
    defaultWindow --> deadline
    deadline{Order deadline found in the text?}
    deadline -- Yes --> clamp[Use it, moved back to the ship window start if it is later]
    deadline -- No --> rule[Use the brand's order deadline rule, which may give no deadline]
    clamp --> passed
    rule --> passed
    passed{Deadline already passed?}
    passed -- No --> preorder([Preorder with ship window and order deadline])
    passed -- Yes --> hasFaire2{Option already has preorder dates on Faire?}
    hasFaire2 -- Yes --> keep
    hasFaire2 -- No --> reviewPassed([Brand review: order deadline passed])
```

Notes:

- The text order deadline comes from the highest precedence source that has one. That can differ from the ship window's.
- Selling plans with an exact fulfillment time give one window spanning them all, skipping past days unless all have passed.
- Outcomes are `PreorderDateResolution`: `Preorder`, `KeepFairePreorderDates`, or `NeedsBrandReview` with a reason.

## Where things are configured

Every setting mentioned above, and where it lives.

| What                                                         | Where                                                                                                                                                                   | Who sets it         |
| ------------------------------------------------------------ | ----------------------------------------------------------------------------------------------------------------------------------------------------------------------- | ------------------- |
| Default ship date keywords ("ships", "ETA", "preorder", ...) | `PREORDER_SYNC_SHIP_DATE_KEYWORDS_BY_LANGUAGE` in `PreorderDateKeywordSetting`, values in `PreorderDateKeywordsByLanguage` (`shop-integration-settings`)                | Faire, per language |
| Default order deadline keywords ("order by", "closes", ...)  | `PREORDER_SYNC_ORDER_DEADLINE_KEYWORDS_BY_LANGUAGE`, same files                                                                                                         | Faire, per language |
| Brand preorder keywords                                      | The keywords on the brand's preorder signal sources. They also count as ship date keywords                                                                              | Brand               |
| Default ship window when none is found                       | Brand preorder sync settings (`brand_link_preorder_sync_settings`): missing ship window handling, start days and window length. See `PreorderMissingShipWindowFallback` | Brand               |
| Order deadline rule                                          | Brand preorder sync settings: no deadline, the ship window start, or N days before it. See `PreorderOrderDeadlineRule`                                                  | Brand               |
| Numeric date order (is 03/04 March 4 or April 3?)            | Derived from the brand's country, then shop language, else month first. See `NumericDateOrderResolver`                                                                  | Derived             |
