"""AquaCo mock: SOAP/XML over HTTP, slow (2-4 s), specific error codes.

Faults: E101 invalid account (account starts with INVALID), E102 amount above the bill amount
(only for accounts listed in BILLS), E103 account suspended (starts with SUSPENDED).
"""
import os, random, re, threading, uuid
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from decimal import Decimal

PORT = int(os.environ.get("PORT", "8082"))
MIN_DELAY = float(os.environ.get("MIN_DELAY", "2"))
MAX_DELAY = float(os.environ.get("MAX_DELAY", "4"))
BILLS = {"WATER-001": Decimal("120.00"), "WATER-002": Decimal("85.50")}
PAYMENTS = {}
LOCK = threading.Lock()


def tag(name, text):
    match = re.search(r"<%s>(.*?)</%s>" % (name, name), text, re.S)
    return match.group(1).strip() if match else ""


def fault(code, text):
    return ('<?xml version="1.0" encoding="UTF-8"?><soap:Envelope '
            'xmlns:soap="http://schemas.xmlsoap.org/soap/envelope/"><soap:Body><soap:Fault>'
            "<faultcode>%s</faultcode><faultstring>%s</faultstring></soap:Fault></soap:Body>"
            "</soap:Envelope>" % (code, text))


def ok(inner):
    return ('<?xml version="1.0" encoding="UTF-8"?><soap:Envelope '
            'xmlns:soap="http://schemas.xmlsoap.org/soap/envelope/"><soap:Body>%s</soap:Body>'
            "</soap:Envelope>" % inner)


class Handler(BaseHTTPRequestHandler):
    def do_GET(self):
        if self.path == "/health":
            return self._send(200, '{"status":"UP","biller":"AQUA_CO"}', "application/json")
        self._send(404, fault("E404", "Not found"))

    def do_POST(self):
        length = int(self.headers.get("Content-Length", "0"))
        raw = self.rfile.read(length).decode("utf-8") if length else ""
        if "<GetPaymentStatus>" in raw:
            ref = tag("PaymentReference", raw)
            with LOCK:
                status = PAYMENTS.get(ref)
            if status is None:
                return self._send(200, ok("<GetPaymentStatusResponse><Status>NOT_FOUND</Status></GetPaymentStatusResponse>"))
            return self._send(200, ok("<GetPaymentStatusResponse><Status>%s</Status></GetPaymentStatusResponse>" % status))
        if "<PayBill>" not in raw:
            return self._send(500, fault("E400", "Unknown operation"))
        ref, account = tag("PaymentReference", raw), tag("AccountNumber", raw)
        try:
            amount = Decimal(tag("Amount", raw))
        except Exception:
            return self._send(500, fault("E400", "Invalid amount"))
        import time
        time.sleep(random.uniform(MIN_DELAY, MAX_DELAY))
        upper = account.upper()
        if upper.startswith("INVALID"):
            return self._send(500, fault("E101", "Invalid subscriber account"))
        if upper.startswith("SUSPENDED"):
            return self._send(500, fault("E103", "Account suspended"))
        if account in BILLS and amount > BILLS[account]:
            return self._send(500, fault("E102", "Amount exceeds the bill amount"))
        with LOCK:
            PAYMENTS[ref] = "PAID"
        self._send(200, ok("<PayBillResponse><Status>PAID</Status><TransactionId>AQ-%s</TransactionId></PayBillResponse>" % uuid.uuid4().hex[:10]))

    def _send(self, code, text, ctype="text/xml; charset=utf-8"):
        raw = text.encode("utf-8")
        try:
            self.send_response(code)
            self.send_header("Content-Type", ctype)
            self.send_header("Content-Length", str(len(raw)))
            self.end_headers()
            self.wfile.write(raw)
        except (BrokenPipeError, ConnectionResetError):
            pass

    def log_message(self, *args):
        pass


if __name__ == "__main__":
    ThreadingHTTPServer(("0.0.0.0", PORT), Handler).serve_forever()
