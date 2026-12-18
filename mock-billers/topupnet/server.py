"""TopUpNet mock: REST/JSON, asynchronous. Replies 202 ACCEPTED, then calls PayLink's webhook.

Phone numbers (for demos and the hard-case tests):
  contains FAIL -> callback reports FAILED
  contains DUP  -> the SUCCESS callback is sent twice with the same eventId
"""
import json, os, threading, time, urllib.request, uuid
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

PORT = int(os.environ.get("PORT", "8083"))
CALLBACK_DELAY = float(os.environ.get("CALLBACK_DELAY", "5"))
TOPUPS = {}
LOCK = threading.Lock()


def post_callback(url, payload):
    request = urllib.request.Request(url, data=json.dumps(payload).encode(),
                                     headers={"Content-Type": "application/json"}, method="POST")
    try:
        urllib.request.urlopen(request, timeout=5).read()
    except Exception as error:  # PayLink may be down: the biller just logs it
        print("callback failed:", error, flush=True)


def deliver(ref, phone, callback_url):
    time.sleep(CALLBACK_DELAY)
    status = "FAILED" if "FAIL" in phone.upper() else "SUCCESS"
    with LOCK:
        TOPUPS[ref] = status
    payload = {"eventId": "TN-" + uuid.uuid4().hex[:12], "paymentRef": ref, "status": status}
    post_callback(callback_url, payload)
    if "DUP" in phone.upper():
        post_callback(callback_url, payload)  # same eventId: duplicate callback


class Handler(BaseHTTPRequestHandler):
    def do_GET(self):
        if self.path == "/health":
            return self._json(200, {"status": "UP", "biller": "TOPUP_NET"})
        if self.path.startswith("/topups/"):
            ref = self.path.rsplit("/", 1)[1]
            with LOCK:
                status = TOPUPS.get(ref)
            return self._json(200, {"status": status or "PENDING"} if status or ref in TOPUPS
                              else {"status": "PENDING"})
        self._json(404, {"error": "NOT_FOUND"})

    def do_POST(self):
        length = int(self.headers.get("Content-Length", "0"))
        try:
            data = json.loads(self.rfile.read(length).decode("utf-8")) if length else {}
            ref, phone, url = data["payment_reference"], str(data["phone_number"]), data["callback_url"]
        except (ValueError, KeyError):
            return self._json(400, {"error": "BAD_REQUEST"})
        if self.path != "/topups":
            return self._json(404, {"error": "NOT_FOUND"})
        threading.Thread(target=deliver, args=(ref, phone, url), daemon=True).start()
        self._json(202, {"status": "ACCEPTED", "payment_reference": ref})

    def _json(self, code, payload):
        raw = json.dumps(payload).encode()
        self.send_response(code)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(raw)))
        self.end_headers()
        self.wfile.write(raw)

    def log_message(self, *args):
        pass


if __name__ == "__main__":
    ThreadingHTTPServer(("0.0.0.0", PORT), Handler).serve_forever()
