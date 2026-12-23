#!/usr/bin/env python3
"""
Estimate Redis memory cost for a single cache.

NEW_SIZE = (AVG_KEY_SIZE + AVG_VALUE_SIZE) * LIVE_KEYS
COMBINED_SIZE = CURRENT_SIZE + NEW_SIZE
Cost = NEW_SIZE * tiered_rate / GiB / month
  where tiered_rate = $13.10 if COMBINED_SIZE > 6.38 GiB else $19.60
"""

REDIS_COST_PER_GIB_HIGH_TIER = 13.10
REDIS_COST_PER_GIB_LOW_TIER = 19.60
TIER_THRESHOLD_GIB = 6.38
GiB = 1024**3


def estimate(
    avg_key_bytes: int,
    avg_value_bytes: int,
    live_keys: int,
    current_size_gib: float,
) -> None:
    new_bytes = (avg_key_bytes + avg_value_bytes) * live_keys
    new_gib = new_bytes / GiB
    combined_gib = current_size_gib + new_gib

    if combined_gib > TIER_THRESHOLD_GIB:
        rate = REDIS_COST_PER_GIB_HIGH_TIER
    else:
        rate = REDIS_COST_PER_GIB_LOW_TIER

    monthly_cost = new_gib * rate

    print(f"New size:       {new_bytes:,} bytes ({new_gib:.4f} GiB)")
    print(f"Current size:   {current_size_gib:.4f} GiB")
    print(f"Combined size:  {combined_gib:.4f} GiB")
    print(
        f"Rate:           ${rate:.2f} / GiB / month (combined {'>' if combined_gib > TIER_THRESHOLD_GIB else '≤'} {TIER_THRESHOLD_GIB} GiB)"
    )
    print(f"Monthly cost:   ${monthly_cost:.4f}")


if __name__ == "__main__":
    import argparse

    parser = argparse.ArgumentParser(
        description=(
            "Estimate the monthly Redis memory cost for a single cache.\n\n"
            "Formula: NEW_SIZE = (AVG_KEY_SIZE + AVG_VALUE_SIZE) × LIVE_KEYS\n"
            "         COMBINED_SIZE = CURRENT_SIZE + NEW_SIZE\n"
            "         RATE = $13.10 / GiB / month if COMBINED_SIZE > 6.38 GiB\n"
            "                $19.60 / GiB / month otherwise\n"
            "         COST = NEW_SIZE × RATE\n\n"
            "LIVE_KEYS is the maximum number of keys present in memory at any "
            "point in time. This is equal to the max number of keys written "
            "during your TTL.\n"
            "  e.g. 100 writes/sec with a 1-hour TTL → 100 × 3600 = 360,000 live keys\n\n"
            "Key and value sizes are in bytes (1 ASCII character ≈ 1 byte)."
        ),
        formatter_class=argparse.RawDescriptionHelpFormatter,
        epilog=(
            "Example:\n"
            "  python redis_cache_cost.py \\\n"
            "    --avg-key-bytes 40 \\\n"
            "    --avg-value-bytes 200 \\\n"
            "    --live-keys 360000 \\\n"
            "    --current-size-gib 5.0"
        ),
    )
    parser.add_argument(
        "--avg-key-bytes",
        type=int,
        required=True,
        help="Average size of a single Redis key string, in bytes",
    )
    parser.add_argument(
        "--avg-value-bytes",
        type=int,
        required=True,
        help="Average size of a single Redis value, in bytes",
    )
    parser.add_argument(
        "--live-keys",
        type=int,
        required=True,
        help="Number of keys alive at once (write_rate_per_sec × ttl_seconds)",
    )
    parser.add_argument(
        "--current-size-gib",
        type=float,
        required=True,
        help="Current size of the cache, in GiB (used to pick the pricing tier)",
    )
    args = parser.parse_args()

    estimate(
        args.avg_key_bytes,
        args.avg_value_bytes,
        args.live_keys,
        args.current_size_gib,
    )
