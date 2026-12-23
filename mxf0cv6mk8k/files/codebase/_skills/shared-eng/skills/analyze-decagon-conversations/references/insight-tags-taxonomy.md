# Insight Tags Taxonomy

Source: `ANALYTICS.DECAGON.CONVERSATION` — `TAGS` column (VARIANT).
Extracted on 2026-04-16 from the last 90 days of data.

Canonical source of truth: [Insight Tags Taxonomy (Notion)](https://www.notion.so/faire/e37173d520e74e14aa3ab530edd02640) — includes L3/L4 breakdowns.

> **Note:** Some canonical tags from the Notion doc may not appear below if they had zero volume in the 90-day extraction window. Tags marked with `*` are from the Notion canonical list but had no recent data.

## How to access in SQL

```sql
TAGS[0]:name::STRING AS insight_l0,  -- "Brand" or "Retailer"
TAGS[1]:name::STRING AS insight_l1,  -- Category (e.g., "Orders")
TAGS[2]:name::STRING AS insight_l2,  -- Subcategory (e.g., "Damaged or missing items")
TAGS[3]:name::STRING AS insight_l3   -- Specific topic (e.g., "Damaged item report")
```

## How to refresh

```sql
SELECT
  TAGS[0]:name::STRING AS insight_l0,
  TAGS[1]:name::STRING AS insight_l1,
  TAGS[2]:name::STRING AS insight_l2,
  COUNT(*) AS conversation_count
FROM ANALYTICS.DECAGON.CONVERSATION
WHERE CREATED_AT >= DATEADD('day', -90, CURRENT_DATE())
  AND TAGS IS NOT NULL
GROUP BY 1, 2, 3
ORDER BY insight_l0, insight_l1, insight_l2
```

---

## Brand

### Faire Programs

| L2 Subcategory | 90-day Volume |
| -------------- | ------------- |
| Exclusivity    | 529           |
| Faire Direct   | 2,880         |
| Faire Market   | 502           |
| Insider        | 436           |
| Refer a brand  | 87            |
| Top Shop       | 997           |

### How Faire Works

| L2 Subcategory             | 90-day Volume |
| -------------------------- | ------------- |
| Benefits for retailers     | 1,701         |
| Brand mobile app\*         | 0             |
| How to fulfill an order    | 82            |
| How to improve performance | 941           |
| How to sell products       | 335           |
| How to set up shop         | 950           |
| Message a retailer         | 1,110         |

### Manage Shop

| L2 Subcategory   | 90-day Volume |
| ---------------- | ------------- |
| Analytics        | 1,261         |
| Customer reviews | 121           |
| Integrations     | 2,493         |
| Shop page        | 469           |
| Shop preferences | 609           |
| Teams            | 69            |

### Marketing Tools

| L2 Subcategory            | 90-day Volume |
| ------------------------- | ------------- |
| Customers page            | 598           |
| Email marketing campaigns | 1,166         |
| Promoted listings         | 445           |
| Promotions                | 1,487         |

### My Account

| L2 Subcategory      | 90-day Volume |
| ------------------- | ------------- |
| Account information | 3,299         |
| Close account       | 1,723         |
| Deactivate Account  | 63            |
| Deactivate account  | 124           |
| Verify account      | 554           |

### Orders

| L2 Subcategory           | 90-day Volume |
| ------------------------ | ------------- |
| Damaged or missing items | 6,603         |
| Edit order               | 3,676         |
| Invoices & payments      | 1,654         |
| Order issues             | 4,019         |
| Order preferences        | 95            |

### Payments

| L2 Subcategory | 90-day Volume |
| -------------- | ------------- |
| Payout issues  | 3,558         |
| Set up payouts | 1,523         |

### Product Catalog

| L2 Subcategory        | 90-day Volume |
| --------------------- | ------------- |
| Add products          | 1,273         |
| Edit products         | 1,759         |
| Get Faire to help     | 52            |
| International pricing | 84            |
| Listing settings      | 2,193         |

### Report an Issue

| L2 Subcategory                        | 90-day Volume |
| ------------------------------------- | ------------- |
| Dispute a review                      | 339           |
| Report a bug                          | 835           |
| Report a mistagged product\*          | 0             |
| Report an issue with retailer         | 2,980         |
| Report fraudulent or prohibited items | 239           |
| Report suspicious account activity    | 18            |
| Request a feature\*                   | 0             |
| Share feedback about Faire            | 166           |

### Shipping

| L2 Subcategory                   | 90-day Volume |
| -------------------------------- | ------------- |
| About shipping                   | 3,314         |
| International shipping & customs | 2,052         |
| Ship on Your Own                 | 3,349         |
| Ship with Faire                  | 3,088         |
| Shipping issues                  | 136           |

---

## Retailer

### Faire Programs

| L2 Subcategory   | 90-day Volume |
| ---------------- | ------------- |
| Exclusivity      | 995           |
| Faire Markets    | 340           |
| Grow with Faire  | 188           |
| Insider          | 854           |
| Open with Faire  | 295           |
| Refer a brand    | 72            |
| Top Shop\*       | 0             |
| Volume pricing\* | 0             |

### How Faire Works

| L2 Subcategory             | 90-day Volume |
| -------------------------- | ------------- |
| About Faire                | 1,794         |
| Faire Direct sign-up offer | 543           |
| Help signing up            | 2,586         |
| How to sell products\*     | 0             |
| How to shop on Faire       | 2,872         |
| Message a brand            | 3,662         |
| Promotions                 | 1,514         |

### Insider

| L2 Subcategory          | 90-day Volume |
| ----------------------- | ------------- |
| Brand no longer covered | 1,025         |
| Pause membership        | 2,933         |

### Invoices

| L2 Subcategory         | 90-day Volume |
| ---------------------- | ------------- |
| About invoices         | 6,276         |
| Download invoices      | 97            |
| Edit invoices          | 19            |
| How to find an invoice | 48            |

### Orders

| L2 Subcategory                   | 90-day Volume |
| -------------------------------- | ------------- |
| Cancel order                     | 2,733         |
| Canceled orders                  | 1,419         |
| Damaged or missing items         | 12,931        |
| Edit order                       | 2,517         |
| International shipping & customs | 1,042         |
| Order issues                     | 3,370         |
| Returns                          | 6,040         |
| Shipping costs                   | 998           |
| Track order                      | 6,337         |

### Payments

| L2 Subcategory         | 90-day Volume |
| ---------------------- | ------------- |
| Credits & promotions\* | 0             |
| Payment issues         | 2,923         |
| Payment methods        | 2,746         |
| Payment plans          | 904           |
| Payment terms          | 3,074         |
| Payout issues\*        | 0             |
| Refunds                | 459           |
| Tax issue              | 75            |

### Report an Issue

| L2 Subcategory                     | 90-day Volume |
| ---------------------------------- | ------------- |
| Closed without response\*          | 0             |
| File brand complaint               | 2,245         |
| Leave a brand review               | 166           |
| Report a bug                       | 3,047         |
| Report fraudulent items\*          | 0             |
| Report incorrect pricing\*         | 0             |
| Report suspicious account activity | 258           |
| Request a feature                  | 63            |
| Share feedback about Faire         | 379           |

### Settings

| L2 Subcategory      | 90-day Volume |
| ------------------- | ------------- |
| Account information | 4,226         |
| Close account       | 626           |
| Deactivate account  | 47            |
| Manage team         | 196           |
| POS integration     | 527           |
| Verify account      | 14,371        |

### Shipping

| L2 Subcategory                     | 90-day Volume |
| ---------------------------------- | ------------- |
| International shipping & customs\* | 0             |
| Ship on Your Own\*                 | 0             |
| Ship with Faire\*                  | 0             |
