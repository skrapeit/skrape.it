from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer


REDIRECTS = {"/redirect": "/redirected/hop", "/redirected/hop": "page"}


class Handler(BaseHTTPRequestHandler):
    def do_GET(self):
        if self.path in REDIRECTS:
            self.send_response(302)
            self.send_header("Location", REDIRECTS[self.path])
            self.send_header("Access-Control-Allow-Origin", "*")
            self.send_header("Content-Length", "0")
            self.end_headers()
            return

        if self.path not in ("/page", "/redirected/page"):
            self.send_error(404)
            return

        body = b'<title>Published library</title><a href="article">Article</a>'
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
