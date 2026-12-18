import json, os
from http.server import BaseHTTPRequestHandler, HTTPServer

PORT = int(os.environ.get("PORT", "8081"))
BILLER = os.environ.get("BILLER", "ELECTRO_CO")

class Handler(BaseHTTPRequestHandler):
    def do_GET(self):
        if self.path == "/health":
            self._json(200, {"status": "UP", "biller": BILLER})
        elif BILLER == "AQUA_CO" and self.path.startswith("/soap"):
            xml = f'<?xml version="1.0" encoding="UTF-8"?><soap:Envelope xmlns:soap="http://schemas.xmlsoap.org/soap/envelope/"><soap:Body><InquiryResponse><biller>{BILLER}</biller><amount>350.00</amount><currency>EGP</currency></InquiryResponse></soap:Body></soap:Envelope>'
            self._xml(200, xml)
        else:
            self._json(200, {"biller": BILLER, "path": self.path, "amount": "350.00", "currency": "EGP"})

    def do_POST(self):
        n = int(self.headers.get("Content-Length", "0"))
        raw = self.rfile.read(n).decode("utf-8", errors="ignore") if n else ""
        if BILLER == "AQUA_CO" and "FAULT" in raw.upper():
            xml = '<?xml version="1.0" encoding="UTF-8"?><soap:Envelope xmlns:soap="http://schemas.xmlsoap.org/soap/envelope/"><soap:Body><soap:Fault><faultcode>Client.InvalidAccount</faultcode><faultstring>Invalid subscriber</faultstring></soap:Fault></soap:Body></soap:Envelope>'
            self._xml(500, xml)
        elif BILLER == "TOPUP_NET":
            self._json(202, {"status": "ACCEPTED", "biller": BILLER, "path": self.path, "async": True})
        else:
            self._json(200, {"status": "CONFIRMED", "biller": BILLER, "path": self.path})

    def _json(self, code, payload):
        body = json.dumps(payload).encode("utf-8")
        self.send_response(code)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def _xml(self, code, xml):
        body = xml.encode("utf-8")
        self.send_response(code)
        self.send_header("Content-Type", "application/xml; charset=utf-8")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def log_message(self, *args):
        pass

if __name__ == "__main__":
    HTTPServer(("0.0.0.0", PORT), Handler).serve_forever()
    