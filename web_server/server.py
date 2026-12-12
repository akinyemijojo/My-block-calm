import http.server
import os
import socketserver

PORT = int(os.environ.get('PORT', 3000))
BASE_DIR = os.path.dirname(os.path.abspath(__file__))
INDEX_FILE = os.path.join(BASE_DIR, 'index.html')
LOCAL_APK_FILE = os.path.join(BASE_DIR, 'app-debug.apk')
APK_FILE = os.path.abspath(os.path.join(BASE_DIR, '..', 'APK_DOWNLOAD', 'app-debug.apk'))
FALLBACK_APK_FILE = os.path.abspath(os.path.join(BASE_DIR, '..', '.build-outputs', 'app-debug.apk'))


def resolve_apk_path():
    for candidate in (LOCAL_APK_FILE, APK_FILE, FALLBACK_APK_FILE):
        if os.path.exists(candidate):
            return candidate
    return None


def build_download_html(apk_size_mb):
    return f"""<!DOCTYPE html>
<html lang="en">
<head>
  <meta charset="UTF-8" />
  <meta name="viewport" content="width=device-width, initial-scale=1.0" />
  <title>Download Block Master APK</title>
  <style>
    * {{ box-sizing: border-box; margin: 0; padding: 0; }}
    body {{
      font-family: -apple-system, BlinkMacSystemFont, 'Segoe UI', Roboto, sans-serif;
      background: #06080D;
      color: #FFFFFF;
      min-height: 100vh;
      display: flex;
      align-items: center;
      justify-content: center;
      padding: 24px;
    }}
    .card {{
      width: 100%;
      max-width: 460px;
      background: #FFFFFF;
      color: #06080D;
      border-radius: 24px;
      padding: 36px 26px;
      box-shadow: 0 28px 64px rgba(0, 0, 0, 0.55);
      text-align: center;
    }}
    .badge {{
      display: inline-block;
      background: #EFF6FF;
      color: #1D4ED8;
      border: 1px solid #DBEAFE;
      font-size: 12px;
      font-weight: 700;
      padding: 6px 12px;
      border-radius: 999px;
      margin-bottom: 16px;
    }}
    h1 {{ font-size: 26px; font-weight: 800; margin-bottom: 10px; }}
    p {{ font-size: 14.5px; color: #475569; line-height: 1.6; margin-bottom: 24px; }}
    .btn {{
      display: block;
      width: 100%;
      background: linear-gradient(135deg, #2563EB, #3B82F6);
      color: #FFFFFF;
      text-decoration: none;
      font-weight: 700;
      font-size: 15.5px;
      padding: 15px 20px;
      border-radius: 14px;
      box-shadow: 0 10px 24px rgba(37, 99, 235, 0.35);
      margin-bottom: 20px;
    }}
    .steps {{
      text-align: left;
      background: #F8FAFC;
      border: 1px solid #E2E8F0;
      border-radius: 14px;
      padding: 16px 18px;
      font-size: 13px;
      color: #334155;
    }}
    .steps h3 {{ font-size: 12px; text-transform: uppercase; letter-spacing: 0.06em; color: #06080D; margin-bottom: 10px; }}
    .steps ol {{ padding-left: 18px; }}
    .steps li {{ margin-bottom: 8px; line-height: 1.5; }}
    .steps li:last-child {{ margin-bottom: 0; }}
    .back-link {{ display: inline-block; margin-top: 16px; font-size: 13px; font-weight: 600; color: #2563EB; text-decoration: none; }}
  </style>
</head>
<body>
  <div class="card">
    <div class="badge">Block Master &bull; Android Build</div>
    <h1>Download Block Master</h1>
    <p>Install the compiled Android APK ({apk_size_mb} MB) to calculate block quantities, Naira BOQ costs, and ask BlockMaster AI.</p>
    <a href="./app-debug.apk" download="BlockMaster.apk" class="btn">Download APK ({apk_size_mb} MB)</a>
    <div class="steps">
      <h3>Install Guide (All Devices)</h3>
      <ol>
        <li><strong>Android Phone:</strong> Tap <strong>Download APK</strong>, open <code>BlockMaster.apk</code>, allow <em>Install from Unknown Sources</em> if prompted, and tap <strong>Install</strong>.</li>
        <li><strong>Laptop (PC/Mac):</strong> Download the file here and send <code>BlockMaster.apk</code> to your Android phone via WhatsApp or USB.</li>
        <li><strong>iPhone / iPad:</strong> iOS cannot install Android <code>.apk</code> files directly — open this link on an Android phone or join the <a href="/#waitlist" style="color:#2563EB;font-weight:700;">Updates Waitlist</a> for future mobile releases.</li>
      </ol>
    </div>
    <a href="/" class="back-link">&larr; Back to Landing Page</a>
  </div>
</body>
</html>"""


class RobustHTTPRequestHandler(http.server.SimpleHTTPRequestHandler):
    def __init__(self, *args, **kwargs):
        super().__init__(*args, directory=BASE_DIR, **kwargs)

    def log_message(self, format, *args):
        pass

    def _clean_path(self):
        return self.path.split('?', 1)[0].split('#', 1)[0]

    def _send_html_headers(self, content_length=None):
        self.send_response(200)
        self.send_header('Content-Type', 'text/html; charset=utf-8')
        self.send_header('Cache-Control', 'no-cache, no-store, must-revalidate')
        self.send_header('Pragma', 'no-cache')
        self.send_header('Expires', '0')
        if content_length is not None:
            self.send_header('Content-Length', str(content_length))
        self.end_headers()

    def _send_apk_headers(self, apk_path):
        self.send_response(200)
        self.send_header('Content-Type', 'application/vnd.android.package-archive')
        self.send_header('Content-Disposition', 'attachment; filename="BlockMaster.apk"')
        self.send_header('X-Content-Type-Options', 'nosniff')
        self.send_header('Cache-Control', 'no-store')
        self.send_header('Content-Length', str(os.path.getsize(apk_path)))
        self.end_headers()

    def do_HEAD(self):
        try:
            req_path = self._clean_path()
            if req_path in ('/', '/index.html'):
                if os.path.exists(INDEX_FILE):
                    self._send_html_headers(os.path.getsize(INDEX_FILE))
                else:
                    self.send_error(404, 'Landing Page Not Found')
            elif req_path in ('/download', '/download.html'):
                apk_path = resolve_apk_path()
                if apk_path:
                    size_mb = f"{os.path.getsize(apk_path) / (1024 * 1024):.1f}"
                    body = build_download_html(size_mb).encode('utf-8')
                    self._send_html_headers(len(body))
                else:
                    self.send_error(404, 'APK File Not Found')
            elif req_path in ('/app-debug.apk', '/BlockMaster.apk'):
                apk_path = resolve_apk_path()
                if apk_path:
                    self._send_apk_headers(apk_path)
                else:
                    self.send_error(404, 'APK File Not Found')
            else:
                super().do_HEAD()
        except Exception:
            pass

    def do_GET(self):
        try:
            req_path = self._clean_path()
            if req_path in ('/', '/index.html'):
                if os.path.exists(INDEX_FILE):
                    with open(INDEX_FILE, 'rb') as f:
                        content = f.read()
                    self._send_html_headers(len(content))
                    self.wfile.write(content)
                else:
                    self.send_error(404, 'Landing Page Not Found')
            elif req_path in ('/download', '/download.html'):
                apk_path = resolve_apk_path()
                if apk_path:
                    size_mb = f"{os.path.getsize(apk_path) / (1024 * 1024):.1f}"
                    body = build_download_html(size_mb).encode('utf-8')
                    self._send_html_headers(len(body))
                    self.wfile.write(body)
                else:
                    self.send_error(404, 'APK File Not Found')
            elif req_path in ('/app-debug.apk', '/BlockMaster.apk'):
                apk_path = resolve_apk_path()
                if apk_path:
                    self._send_apk_headers(apk_path)
                    with open(apk_path, 'rb') as f:
                        while True:
                            chunk = f.read(65536)
                            if not chunk:
                                break
                            self.wfile.write(chunk)
                else:
                    self.send_error(404, 'APK File Not Found')
            else:
                super().do_GET()
        except (BrokenPipeError, ConnectionResetError):
            pass
        except Exception:
            pass


def run_server():
    socketserver.ThreadingTCPServer.allow_reuse_address = True
    with socketserver.ThreadingTCPServer(('0.0.0.0', PORT), RobustHTTPRequestHandler) as httpd:
        print(f"Starting Block Master web server on port {PORT}...")
        try:
            httpd.serve_forever()
        except KeyboardInterrupt:
            print("Stopping server.")
            httpd.server_close()


if __name__ == '__main__':
    run_server()
