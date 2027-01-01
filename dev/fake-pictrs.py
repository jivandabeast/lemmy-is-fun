"""Stands in for pict-rs, Lemmy's picture server, in tests. Keeps pictures in memory and never changes them."""
import json, re, secrets, urllib.parse
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

pictures = {}  # File name: (content type, bytes, delete token)
DETAILS = {"width": 640, "height": 480, "content_type": "image/png", "created_at": "2027-01-01T00:00:00Z"}


class Handler(BaseHTTPRequestHandler):
    def answer(self, code, body=b"", type="application/json"):
        body = body if isinstance(body, bytes) else json.dumps(body).encode()
        self.send_response(code)
        self.send_header("Content-Type", type)
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def read_body(self):
        if self.headers.get("Transfer-Encoding", "").lower() != "chunked":
            return self.rfile.read(int(self.headers.get("Content-Length") or 0))
        parts = []
        while size := int(self.rfile.readline().split(b";")[0], 16):
            parts.append(self.rfile.read(size))
            self.rfile.readline()
        self.rfile.readline()
        return b"".join(parts)

    def do_POST(self):
        boundary = re.search(r'boundary="?([^";]+)', self.headers.get("Content-Type", ""))
        body = self.read_body()
        if not boundary:
            return self.answer(400, {"msg": "No picture"})
        head, _, rest = body.partition(b"\r\n\r\n")
        data = rest.split(b"\r\n--" + boundary[1].encode())[0]
        kind = re.search(rb"content-type:\s*(image/[\w.+-]+)", head, re.I)
        kind = kind[1].decode() if kind else "image/png"
        name, token = f"{secrets.token_hex(8)}.{kind.split('/')[1]}", secrets.token_hex(8)
        pictures[name] = (kind, data, token)
        self.answer(201, {"msg": "ok", "files": [{"file": name, "delete_token": token, "details": DETAILS | {"content_type": kind}}]})

    def do_GET(self):
        url = urllib.parse.urlparse(self.path)
        name = urllib.parse.parse_qs(url.query).get("src", [url.path.rsplit("/", 1)[-1]])[0]
        if name not in pictures:
            return self.answer(404, {"msg": "Not found"})
        kind, data, token = pictures[name]
        if "/delete/" in url.path:
            if token not in url.path:
                return self.answer(403, {"msg": "Wrong token"})
            del pictures[name]
            return self.answer(204)
        if "/details/" in url.path:
            return self.answer(200, DETAILS | {"content_type": kind})
        self.answer(200, data, kind)

    do_DELETE = do_GET


ThreadingHTTPServer(("127.0.0.1", 8080), Handler).serve_forever()
