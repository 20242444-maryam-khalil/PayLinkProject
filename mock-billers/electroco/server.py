"""ElectroCo mock, API v2: REST/JSON, amounts in piasters, HMAC-signed requests.

Special meter numbers (for demos and the hard-case tests):
  SLOW...   answers after 12 seconds (longer than PayLink's 10 s timeout) but still records the payment
  REFUSE... answers REJECTED
"""
import hashlib, hmac, json, os, threading, time, uuid
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

PORT = int(os.environ.get("PORT", "8081"))
SECRET = os.environ.get("ELECTROCO_SIGNING_SECRET", "paylink-electro-v2-dev-secret").encode()
SLOW_SECONDS = float(os.environ.get("SLOW_SECONDS", "12"))
PAYMENTS = {}
LOCK = threading.Lock()


class Handler(BaseHTTPRequestHandler):
    def _signature_ok(self, body):
        ts = self.headers.get("X-PayLink-Timestamp", "")
        given = self.headers.get("X-PayLink-Signature", "")
        expected = hmac.new(SECRET, (ts + "." + body).encode(), hashlib.sha256).hexdigest()
        return bool(ts) and hmac.compare_digest(expected, given)

    def do_GET(self):
        if self.path == "/health":
            return self._json(200, {"status": "UP", "biller": "ELECTRO_CO"})
        if self.path.startswith("/v2/payments/"):
            if not self._signature_ok(""):
                return self._json(401, {"error": "INVALID_SIGNATURE"})
            ref = self.path.rsplit("/", 1)[1]
            with LOCK:
                record = PAYMENTS.get(ref)
            if record is None:
                return self._json(404, {"status": "NOT_FOUND"})
            return self._json(200, record)
        self._json(404, {"error": "NOT_FOUND"})

    def do_POST(self):
        length = int(self.headers.get("Content-Length", "0"))
        body = self.rfile.read(length).decode("utf-8") if length else ""
        if self.path != "/v2/payments":
            return self._json(404, {"error": "NOT_FOUND"})
        if not self._signature_ok(body):
            return self._json(401, {"error": "INVALID_SIGNATURE"})
        try:
            data = json.loads(body)
            ref = data["payment_reference"]
            meter = str(data["meter_number"])
            piasters = int(data["amount_piasters"])
        except (ValueError, KeyError, TypeError):
            return self._json(400, {"error": "BAD_REQUEST"})
        with LOCK:
            existing = PAYMENTS.get(ref)
        if existing:
            return self._json(200, existing)  # idempotent on payment_reference
        if meter.upper().startswith("SLOW"):
            time.sleep(SLOW_SECONDS)
        if meter.upper().startswith("REFUSE"):
            record = {"status": "REJECTED", "reason": "METER_BLOCKED", "payment_reference": ref}
        else:
            record = {"status": "PAID", "transaction_id": "EC-" + uuid.uuid4().hex[:10],
                      "payment_reference": ref, "amount_piasters": piasters}
        with LOCK:
            PAYMENTS[ref] = record
        self._json(200, record)

    def _json(self, code, payload):
        raw = json.dumps(payload).encode()
        try:
            self.send_response(code)
            self.send_header("Content-Type", "application/json")
            self.send_header("Content-Length", str(len(raw)))
            self.end_headers()
            self.wfile.write(raw)
        except (BrokenPipeError, ConnectionResetError):
            pass  # PayLink gave up waiting (timeout): the payment is still recorded

    def log_message(self, *args):
        pass


if __name__ == "__main__":
    ThreadingHTTPServer(("0.0.0.0", PORT), Handler).serve_forever()
