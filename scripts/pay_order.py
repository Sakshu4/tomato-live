"""Send a correctly signed local payment.succeeded webhook for one demo order."""

import argparse
import hashlib
import hmac
import json
import os
import time
import urllib.error
import urllib.request
import uuid


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--order-id", required=True)
    parser.add_argument("--amount", type=float, default=28.50)
    parser.add_argument("--base-url", default=os.getenv("TOMATO_API_URL", "http://localhost:8080"))
    parser.add_argument(
        "--webhook-secret",
        default=os.getenv("PAYMENT_WEBHOOK_SECRET", "whsec_aiopen_r2_test"),
    )
    args = parser.parse_args()
    timestamp = str(int(time.time()))
    body = json.dumps(
        {
            "id": f"demo-payment-{uuid.uuid4()}",
            "type": "payment.succeeded",
            "data": {"order_id": args.order_id, "amount": args.amount},
        },
        separators=(",", ":"),
    ).encode()
    digest = hmac.new(
        args.webhook_secret.encode(), timestamp.encode() + b"." + body, hashlib.sha256
    ).hexdigest()
    request = urllib.request.Request(
        f"{args.base_url.rstrip('/')}/api/payments/webhook",
        data=body,
        headers={
            "Content-Type": "application/json",
            "X-Signature": f"t={timestamp},v1={digest}",
        },
        method="POST",
    )
    try:
        with urllib.request.urlopen(request, timeout=15) as response:
            print(f"Payment webhook accepted ({response.status}). Refresh the order in Tomato Live.")
    except urllib.error.HTTPError as error:
        detail = error.read().decode(errors="replace")
        raise SystemExit(f"Payment webhook failed ({error.code}): {detail}") from error


if __name__ == "__main__":
    main()
