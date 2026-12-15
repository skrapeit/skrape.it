import base64
import json
import time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer


REDIRECTS = {"/redirect": "/redirected/hop", "/redirected/hop": "page"}
PROXY_AUTH = "Basic " + base64.b64encode(b"user:pass:@%").decode()


class Handler(BaseHTTPRequestHandler):
    def do_OPTIONS(self):
        if self.path != "/render":
            self.send_error(404)
            return
        self.send_response(204)
        self.send_header("Access-Control-Allow-Origin", "*")
        self.send_header("Access-Control-Allow-Methods", "POST")
        self.send_header("Access-Control-Allow-Headers", "Authorization, Content-Type")
        self.end_headers()

    def do_POST(self):
        if self.path != "/render":
            self.send_error(404)
            return
        payload = json.loads(self.rfile.read(int(self.headers["Content-Length"])))
        expected = {
            "version": 1,
            "url": "https://example.test/form",
            "timeoutMillis": 5000,
            "steps": [
                {"type": "fill", "selector": "input", "value": "Kotlin"},
                {"type": "press", "key": "Enter"},
            ],
        }
        if payload.get("proxyProfile") == "residential-de":
            expected.update(version=2, proxyProfile="residential-de")
        if self.headers.get("Authorization") != "Bearer test-fixture" or payload != expected:
            self.send_error(400)
            return
        url = "https://example.test/result"
        body = json.dumps({
            "version": expected["version"],
            "url": url,
            "html": "<title>Remote rendered</title>",
            "navigation": {
                "status": 418,
                "statusText": "Teapot",
                "responseUrl": url,
                "headers": [["Set-Cookie", "first=one; HttpOnly"], ["Set-Cookie", "second=two"]],
            },
        }).encode()
        self.send_response(200)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(body)))
        self.send_header("Access-Control-Allow-Origin", "*")
        self.end_headers()
        self.wfile.write(body)

    def do_GET(self):
        if self.path == "http://origin.test/page":
            if self.headers.get("Proxy-Authorization") != PROXY_AUTH:
                self.send_response(407)
                self.send_header("Proxy-Authenticate", 'Basic realm="fixture"')
                self.end_headers()
                return
            self.path = "/page"

        if self.path == "/slow":
            # Keep the connection open beyond the consumer deadline without writing to a closed socket.
            time.sleep(3)
            self.close_connection = True
            return

        if self.path in REDIRECTS:
            self.send_response(302)
            self.send_header("Location", REDIRECTS[self.path])
            self.send_header("Access-Control-Allow-Origin", "*")
            self.send_header("Content-Length", "0")
            self.end_headers()
            return

        if self.path in ("/page", "/redirected/page"):
            body = b'<title>Published library</title><a href="article">Article</a>'
        elif self.path == "/article":
            body = b'<h1>News</h1><p class="author">Alex</p>'
        elif self.path == "/anonymous":
            body = b'<h1>News</h1>'
        else:
            self.send_error(404)
            return

        self.send_response(200)
        self.send_header("Content-Type", "text/html; charset=utf-8")
        self.send_header("Content-Length", str(len(body)))
        self.send_header("Access-Control-Allow-Origin", "*")
        self.send_header("Access-Control-Expose-Headers", "X-Trace")
        self.send_header("X-Trace", "first")
        self.send_header("X-Trace", "second")
        self.send_header("Set-Cookie", "first=one; HttpOnly")
        self.send_header("Set-Cookie", "second=two; Expires=Wed, 21 Oct 2037 07:28:00 GMT")
        self.end_headers()
        self.wfile.write(body)


with ThreadingHTTPServer(("127.0.0.1", 18765), Handler) as server:
    server.serve_forever()
