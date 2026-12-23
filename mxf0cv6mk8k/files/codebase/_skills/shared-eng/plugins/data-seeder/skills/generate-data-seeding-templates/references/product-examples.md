# Generate Product Template — Examples

Each product template file must be a **single JSON object** (not an array).
To create N distinct products, write N separate single-object files and wire each as its own
row in `data_template.json` under `brands[].products[]`.

---

## Example 1: Candles (3 products)

**Input:** `{ "brand_name": "Artisan Candles", "brand_alias": "artisancandles", "num_products": 3 }`

Three products → three files, each a single object.

**`data/common/e2e/generate-data/templates/product/product_1.json`**

```json
{
  "name": "Lavender Dreams Candle",
  "description": "Hand-poured soy candle with natural lavender essential oils. Burns 40+ hours.",
  "wholesalePrice": 1750,
  "retailPrice": 3499,
  "minOrderQuantity": 6,
  "unitMultiplier": 6
}
```

**`data/common/e2e/generate-data/templates/product/product_2.json`**

```json
{
  "name": "Vanilla Bean Candle",
  "description": "Rich vanilla scented candle made from premium soy wax. Long-lasting fragrance.",
  "wholesalePrice": 1650,
  "retailPrice": 3299,
  "minOrderQuantity": 6,
  "unitMultiplier": 6
}
```

**`data/common/e2e/generate-data/templates/product/product_3.json`**

```json
{
  "name": "Ocean Breeze Candle",
  "description": "Fresh, clean scent reminiscent of coastal air. Perfect for any room.",
  "wholesalePrice": 1850,
  "retailPrice": 3699,
  "minOrderQuantity": 6,
  "unitMultiplier": 6
}
```

Wire all three into `data_template.json` under `brands[].products[]`:

```json
"products": [
  { "label": "PRODUCT_1", "templateFile": "templates/product/product_1.json", "numProducts": 1 },
  { "label": "PRODUCT_2", "templateFile": "templates/product/product_2.json", "numProducts": 1 },
  { "label": "PRODUCT_3", "templateFile": "templates/product/product_3.json", "numProducts": 1 }
]
```

---

## Example 2: Jewelry (5 products)

**Input:** `{ "brand_name": "Jade's Jewelry", "brand_alias": "jadesjewelry", "num_products": 5 }`

Five products → five files. Only the first two are shown in full; the rest follow the same pattern.

**`data/sandbox/android/generate-data/templates/product/product_1.json`**

```json
{
  "name": "Handmade Silver Necklace",
  "description": "Handcrafted sterling silver necklace with intricate chain design. Perfect for everyday wear.",
  "wholesalePrice": 4500,
  "retailPrice": 8999,
  "minOrderQuantity": 3,
  "unitMultiplier": 3
}
```

**`data/sandbox/android/generate-data/templates/product/product_2.json`**

```json
{
  "name": "Artisan Gold Bracelet",
  "description": "Elegant gold-plated bracelet with delicate links. Hypoallergenic materials.",
  "wholesalePrice": 7500,
  "retailPrice": 14999,
  "minOrderQuantity": 3,
  "unitMultiplier": 3
}
```

_(product_3.json … product_5.json follow the same structure with their own names, descriptions, and prices in the $30–$300 retail range expressed as integer cents.)_

Wire all five into `data_template.json`:

```json
"products": [
  { "label": "PRODUCT_1", "templateFile": "templates/product/product_1.json", "numProducts": 1 },
  { "label": "PRODUCT_2", "templateFile": "templates/product/product_2.json", "numProducts": 1 },
  { "label": "PRODUCT_3", "templateFile": "templates/product/product_3.json", "numProducts": 1 },
  { "label": "PRODUCT_4", "templateFile": "templates/product/product_4.json", "numProducts": 1 },
  { "label": "PRODUCT_5", "templateFile": "templates/product/product_5.json", "numProducts": 1 }
]
```

---

## Example 3: Pottery (4 products)

**Input:** `{ "brand_name": "Mountain View Pottery", "brand_alias": "mountainviewpottery", "num_products": 4 }`

**`data/prerelease/pos/generate-data/templates/product/product_1.json`**

```json
{
  "name": "Handcrafted Ceramic Bowl",
  "description": "Artisan-made ceramic bowl with glossy glaze finish. Microwave and dishwasher safe.",
  "wholesalePrice": 2300,
  "retailPrice": 4599,
  "minOrderQuantity": 4,
  "unitMultiplier": 4
}
```

**`data/prerelease/pos/generate-data/templates/product/product_2.json`**

```json
{
  "name": "Stoneware Dinner Plate Set",
  "description": "Set of 4 durable stoneware plates with rustic speckled glaze. Perfect for everyday dining.",
  "wholesalePrice": 4500,
  "retailPrice": 8999,
  "minOrderQuantity": 2,
  "unitMultiplier": 2
}
```

**`data/prerelease/pos/generate-data/templates/product/product_3.json`**

```json
{
  "name": "Artisan Coffee Mug",
  "description": "Hand-thrown ceramic mug with comfortable handle. Holds 12oz.",
  "wholesalePrice": 1650,
  "retailPrice": 3299,
  "minOrderQuantity": 6,
  "unitMultiplier": 6
}
```

**`data/prerelease/pos/generate-data/templates/product/product_4.json`**

```json
{
  "name": "Decorative Ceramic Vase",
  "description": "Beautiful handmade vase with organic shape and matte finish. Great for fresh flowers.",
  "wholesalePrice": 3400,
  "retailPrice": 6799,
  "minOrderQuantity": 2,
  "unitMultiplier": 2
}
```

Wire all four into `data_template.json`:

```json
"products": [
  { "label": "PRODUCT_1", "templateFile": "templates/product/product_1.json", "numProducts": 1 },
  { "label": "PRODUCT_2", "templateFile": "templates/product/product_2.json", "numProducts": 1 },
  { "label": "PRODUCT_3", "templateFile": "templates/product/product_3.json", "numProducts": 1 },
  { "label": "PRODUCT_4", "templateFile": "templates/product/product_4.json", "numProducts": 1 }
]
```

## Price Ranges by Category (retail, integer cents)

| Category   | Range (cents) | Example retail |
| ---------- | ------------- | -------------- |
| Candles    | 1500–5000     | $15–$50        |
| Jewelry    | 3000–30000    | $30–$300       |
| Pottery    | 2500–15000    | $25–$150       |
| Home Goods | 2000–10000    | $20–$100       |
