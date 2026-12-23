#!/usr/bin/env python3
"""
Estimate DynamoDB table costs (on-demand pricing, us-east-1).

Verify current prices at https://aws.amazon.com/dynamodb/pricing/on-demand/
"""

# Cost per GB per month.
STORAGE_COST_PER_GB = 0.25
# Cost per  million Read Capacity Units (1 RCU = 4 KB strongly-consistent read)
# Multiplied by 2 to include replication.
READ_COST_PER_MILLION_RCU = 0.125 * 2.0
# Cost per  million Write Capacity Units (1 WCU = 1 KB write)
# Multiplied by 2 to include replication.
WRITE_COST_PER_MILLION_WCU = 0.625 * 2.0

GB = 1_000**3
RCU_SIZE_BYTES = 4_096  # 4 KB per RCU
WCU_SIZE_BYTES = 1_024  # 1 KB per WCU


def _rcus_for_item(item_bytes: int) -> int:
    return max(1, -(-item_bytes // RCU_SIZE_BYTES))  # ceiling division


def _wcus_for_item(item_bytes: int) -> int:
    return max(1, -(-item_bytes // WCU_SIZE_BYTES))


def estimate(
    avg_item_bytes: int,
    total_items: int,
    reads_per_sec: float,
    writes_per_sec: float,
) -> None:
    storage_bytes = avg_item_bytes * total_items
    storage_gb = storage_bytes / GB
    storage_cost = storage_gb * STORAGE_COST_PER_GB

    rcus_per_read = _rcus_for_item(avg_item_bytes)
    wcus_per_write = _wcus_for_item(avg_item_bytes)

    seconds_per_month = 30 * 24 * 3600
    total_rcus = reads_per_sec * rcus_per_read * seconds_per_month
    total_wcus = writes_per_sec * wcus_per_write * seconds_per_month

    read_cost = (total_rcus / 1_000_000) * READ_COST_PER_MILLION_RCU
    write_cost = (total_wcus / 1_000_000) * WRITE_COST_PER_MILLION_WCU
    total_cost = storage_cost + read_cost + write_cost

    print(f"Storage:       {storage_bytes:,} bytes ({storage_gb:.4f} GB)")
    print(f"               ${storage_cost:.2f} / month")
    print(
        f"Reads:         {reads_per_sec:.1f} reads/sec  →  {total_rcus:,.0f} RCUs/month  ({rcus_per_read} RCU/item)"
    )
    print(f"               ${read_cost:.2f} / month")
    print(
        f"Writes:        {writes_per_sec:.1f} writes/sec  →  {total_wcus:,.0f} WCUs/month  ({wcus_per_write} WCU/item)"
    )
    print(f"               ${write_cost:.2f} / month")
    print(f"Total:         ${total_cost:.2f} / month")

    if total_cost > 3000:
        print(
            "\nNote: at this size we usually switch to provisioned mode with "
            "autoscaling capacity, which will be more expensive than this "
            "estimate and more complex to estimate."
        )


if __name__ == "__main__":
    import argparse

    parser = argparse.ArgumentParser(
        description=(
            "Estimate the monthly DynamoDB cost for a table (on-demand, us-east-1).\n\n"
            "Pricing (on-demand) — verify at https://aws.amazon.com/dynamodb/pricing/on-demand/\n"
            "  Storage: $0.25 / GB / month\n"
            "  Reads:   $0.25 / million RCUs  (1 RCU = 4 KB strongly-consistent read)\n"
            "  Writes:  $1.25 / million WCUs  (1 WCU = 1 KB write)\n\n"
            "Item sizes are in bytes. Capacity units are always rounded up to the\n"
            "nearest whole unit (e.g. a 5 KB item consumes 2 RCUs, 5 WCUs)."
        ),
        formatter_class=argparse.RawDescriptionHelpFormatter,
        epilog=(
            "Example:\n"
            "  python dynamo_table_cost.py \\\n"
            "    --avg-item-bytes 512 \\\n"
            "    --total-items 50000000 \\\n"
            "    --reads-per-sec 500 \\\n"
            "    --writes-per-sec 100"
        ),
    )
    parser.add_argument(
        "--avg-item-bytes",
        type=int,
        required=True,
        help="Average size of a single DynamoDB item, in bytes",
    )
    parser.add_argument(
        "--total-items",
        type=int,
        required=True,
        help="Total number of items stored in the table",
    )
    parser.add_argument(
        "--reads-per-sec",
        type=float,
        required=True,
        help="Average strongly-consistent read throughput (reads/sec)",
    )
    parser.add_argument(
        "--writes-per-sec",
        type=float,
        required=True,
        help="Average write throughput (writes/sec)",
    )
    args = parser.parse_args()

    estimate(
        args.avg_item_bytes, args.total_items, args.reads_per_sec, args.writes_per_sec
    )
