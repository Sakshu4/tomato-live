#!/usr/bin/env python3
"""Create 200 paid orders, move 100 riders, and exercise live dispatch for two minutes."""

import argparse
import concurrent.futures
import hashlib
import hmac
import json
import math
import os
import time
import urllib.error
import urllib.request
import uuid


def request_json(base_url, path, method="GET", token=None, body=None, extra_headers=None):
    headers = {"Accept": "application/json"}
    if token:
        headers["Authorization"] = f"Bearer {token}"
    if body is not None:
        headers["Content-Type"] = "application/json"
    if extra_headers:
        headers.update(extra_headers)
    payload = None if body is None else body if isinstance(body, bytes) else json.dumps(
        body, separators=(",", ":")
    ).encode()
    request = urllib.request.Request(
        f"{base_url.rstrip('/')}{path}", data=payload, headers=headers, method=method
    )
    try:
        with urllib.request.urlopen(request, timeout=15) as response:
            data = response.read()
            return None if not data else json.loads(data)
    except urllib.error.HTTPError as error:
        detail = error.read().decode(errors="replace")
        raise RuntimeError(f"{method} {path} returned {error.code}: {detail}") from error


def create_paid_ready_order(base_url, secret, customer, restaurant, index, near):
    order = request_json(
        base_url,
        "/api/orders",
        method="POST",
        token=customer["token"],
        extra_headers={"Idempotency-Key": f"sim-{index}-{uuid.uuid4()}"},
        body={
            "restaurant_id": restaurant["id"],
            "total": 20.00,
            "delivery_lat": near["lat"] + ((index % 11) - 5) * 0.0007,
            "delivery_lng": near["lng"] + ((index % 13) - 6) * 0.0007,
        },
    )
    event = {
        "id": f"sim-event-{uuid.uuid4()}",
        "type": "payment.succeeded",
        "data": {"order_id": order["id"], "amount": 20.00},
    }
    raw = json.dumps(event, separators=(",", ":")).encode()
    timestamp = str(int(time.time()))
    signature = hmac.new(
        secret.encode(), timestamp.encode() + b"." + raw, hashlib.sha256
    ).hexdigest()
    request_json(
        base_url,
        "/api/payments/webhook",
        method="POST",
        body=raw,
        extra_headers={"X-Signature": f"t={timestamp},v1={signature}"},
    )
    request_json(
        base_url,
        f"/api/orders/{order['id']}/status",
        method="POST",
        token=restaurant["token"],
        body={"status": "READY"},
    )
    return order["id"]


def move_and_accept(base_url, rider, index, near, elapsed, update_location):
    if update_location:
        angle = elapsed * 0.25 + index * 2 * math.pi / 100
        lat = near["lat"] + math.sin(angle) * 0.004
        lng = near["lng"] + math.cos(angle) * 0.004
        request_json(
            base_url,
            f"/api/riders/{rider['id']}/location",
            method="POST",
            token=rider["token"],
            body={"lat": lat, "lng": lng},
        )
    offers = request_json(
        base_url, f"/api/riders/{rider['id']}/offers", token=rider["token"]
    )["offers"]
    completed = 0
    for offer in offers:
        try:
            request_json(
                base_url,
                f"/api/riders/{rider['id']}/offers/{offer['offer_id']}/accept",
                method="POST",
                token=rider["token"],
                body={},
            )
        except RuntimeError as error:
            if "returned 409" in str(error):
                continue
            raise
        request_json(
            base_url,
            f"/api/orders/{offer['order_id']}/status",
            method="POST",
            token=rider["token"],
            body={"status": "PICKED_UP"},
        )
        request_json(
            base_url,
            f"/api/orders/{offer['order_id']}/status",
            method="POST",
            token=rider["token"],
            body={"status": "DELIVERED"},
        )
        completed += 1
    return completed


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument(
        "--base-url", default=os.getenv("TOMATO_API_URL", "http://localhost:8080")
    )
    parser.add_argument("--orders", type=int, default=200)
    parser.add_argument("--riders", type=int, default=100)
    parser.add_argument("--duration-seconds", type=int, default=120)
    parser.add_argument(
        "--webhook-secret",
        default=os.getenv("PAYMENT_WEBHOOK_SECRET", "whsec_aiopen_r2_test"),
    )
    parser.add_argument("--lat", type=float, default=37.7749)
    parser.add_argument("--lng", type=float, default=-122.4194)
    args = parser.parse_args()

    if args.orders < 1 or args.riders < 1 or args.duration_seconds < 10:
        parser.error("orders/riders must be positive and duration must be at least 10 seconds")
    near = {"lat": args.lat, "lng": args.lng}
    actors = request_json(
        args.base_url,
        "/api/eval/actors",
        method="POST",
        body={
            "riders": args.riders,
            "restaurants": 1,
            "customers": args.orders,
            "near": near,
            "rider_capacity": 2,
        },
    )
    restaurant = actors["restaurants"][0]
    riders = actors["riders"]
    with concurrent.futures.ThreadPoolExecutor(max_workers=32) as executor:
        tasks = [
            executor.submit(
                create_paid_ready_order,
                args.base_url,
                args.webhook_secret,
                actors["customers"][index],
                restaurant,
                index,
                near,
            )
            for index in range(args.orders)
        ]
        order_ids = [task.result() for task in concurrent.futures.as_completed(tasks)]
    print(f"Created and queued {len(order_ids)} paid READY orders.")

    delivered = 0
    started = time.monotonic()
    next_location_update = 0.0
    with concurrent.futures.ThreadPoolExecutor(max_workers=args.riders) as executor:
        while time.monotonic() - started < args.duration_seconds:
            elapsed = time.monotonic() - started
            update_location = elapsed >= next_location_update
            if update_location:
                next_location_update += 5.0
            tasks = [
                executor.submit(
                    move_and_accept,
                    args.base_url,
                    rider,
                    index,
                    near,
                    elapsed,
                    update_location,
                )
                for index, rider in enumerate(riders)
            ]
            delivered += sum(task.result() for task in tasks)
            if int(elapsed) % 20 < 2:
                print(f"{int(elapsed)}s elapsed; {delivered}/{args.orders} delivered.")
            time.sleep(2)

    print(
        f"Simulation finished: {len(order_ids)} orders queued, "
        f"{delivered} delivered, {args.riders} riders moved for "
        f"{args.duration_seconds} seconds."
    )
    if delivered < args.orders:
        raise SystemExit(1)


if __name__ == "__main__":
    main()
