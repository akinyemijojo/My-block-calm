import http.server
import socketserver
import os

PORT = 3000
APK_PATH = "./APK_DOWNLOAD/app-debug.apk"

HTML_TEMPLATE = """<!DOCTYPE html>
<html lang="en">
<head>
    <meta charset="UTF-8">
    <meta name="viewport" content="width=device-width, initial-scale=1.0">
    <title>Download Block Master Pro</title>
    <link href="https://fonts.googleapis.com/css2?family=Plus+Jakarta+Sans:wght@400;500;700;800&display=swap" rel="stylesheet">
    <style>
        body {
            font-family: 'Plus Jakarta Sans', -apple-system, BlinkMacSystemFont, sans-serif;
            background-color: #FAF9F6;
            color: #1A1C1E;
            margin: 0;
            padding: 0;
            display: flex;
            justify-content: center;
            align-items: center;
            min-height: 100vh;
        }
        .container {
            max-width: 480px;
            width: 100%;
            padding: 40px 24px;
            text-align: center;
        }
        .card {
            background: #FFFFFF;
            border-radius: 28px;
            padding: 36px 24px;
            box-shadow: 0 4px 20px rgba(0, 0, 0, 0.05);
            border: 1px solid rgba(254, 192, 7, 0.2);
        }
        .icon-container {
            width: 80px;
            height: 80px;
            background-color: #FEF3D6;
            border-radius: 50%;
            display: flex;
            justify-content: center;
            align-items: center;
            margin: 0 auto 24px auto;
            border: 2px solid #FEC007;
        }
        .icon {
            font-size: 40px;
        }
        h1 {
            font-size: 24px;
            font-weight: 800;
            margin: 0 0 8px 0;
            color: #1A1C1E;
            letter-spacing: -0.5px;
        }
        .subtitle {
            font-size: 14px;
            color: #FEA500;
            font-weight: 700;
            text-transform: uppercase;
            letter-spacing: 1.5px;
            margin-bottom: 20px;
        }
        p {
            font-size: 15px;
            color: #43474E;
            line-height: 1.6;
            margin: 0 0 32px 0;
        }
        .download-btn {
            display: inline-flex;
            align-items: center;
            justify-content: center;
            background-color: #FEC007;
            color: #000000;
            text-decoration: none;
            padding: 16px 32px;
            border-radius: 16px;
            font-weight: 700;
            font-size: 16px;
            box-shadow: 0 4px 12px rgba(254, 192, 7, 0.3);
            transition: all 0.2s ease;
            width: 100%;
            box-sizing: border-box;
        }
        .download-btn:hover {
            background-color: #EEB300;
            transform: translateY(-2px);
        }
        .download-btn:active {
            transform: translateY(0);
        }
        .instructions {
            margin-top: 36px;
            text-align: left;
            background: #F4F3EF;
            border-radius: 16px;
            padding: 20px;
            border: 1px solid rgba(0, 0, 0, 0.05);
        }
        .instructions h3 {
            margin: 0 0 12px 0;
            font-size: 14px;
            font-weight: 700;
            color: #1A1C1E;
            text-transform: uppercase;
            letter-spacing: 0.5px;
        }
        .instructions ol {
            margin: 0;
            padding-left: 20px;
            font-size: 13px;
            color: #43474E;
        }
        .instructions li {
            margin-bottom: 10px;
            line-height: 1.5;
        }
        .instructions li:last-child {
            margin-bottom: 0;
        }
        .footer {
            margin-top: 24px;
            font-size: 11px;
            color: #8C9199;
        }
    </style>
</head>
<body>
    <div class="container">
        <div class="card">
            <div class="icon-container">
                <span class="icon">🚧</span>
            </div>
            <h1>Block Master Pro</h1>
            <div class="subtitle">Civil Engineering Suite</div>
            <p>Your secure sandcrete block and masonry estimates app is compiled and ready for installation on your Android device.</p>
            
            <a href="/app-debug.apk" class="download-btn">
                Download APK (21.3 MB)
            </a>

            <div class="instructions">
                <h3>Installation Guide</h3>
                <ol>
                    <li>Tap the yellow <strong>Download APK</strong> button above to download the file directly on your phone.</li>
                    <li>Open the downloaded <code>app-debug.apk</code> from your notifications or Downloads folder.</li>
                    <li>If prompted, enable <strong>"Install from Unknown Sources"</strong> for your browser/file explorer. This is completely safe since this is a private debug build.</li>
                    <li>Tap <strong>Install</strong> and enjoy your Block Master app!</li>
                </ol>
            </div>
        </div>
        <div class="footer">
            Compiled directly from source • LASUSTECH Civil Pro v2.1.2026
        </div>
    </div>
</body>
</html>
"""

class APKHTTPRequestHandler(http.server.BaseHTTPRequestHandler):
    def do_GET(self):
        try:
            if self.path == '/' or self.path == '/index.html':
                self.send_response(200)
                self.send_header("Content-Type", "text/html; charset=utf-8")
                self.end_headers()
                self.wfile.write(HTML_TEMPLATE.encode('utf-8'))
            elif self.path == '/app-debug.apk':
                if os.path.exists(APK_PATH):
                    size = os.path.getsize(APK_PATH)
                    self.send_response(200)
                    self.send_header("Content-Type", "application/vnd.android.package-archive")
                    self.send_header("Content-Disposition", 'attachment; filename="app-debug.apk"')
                    self.send_header("Content-Length", str(size))
                    self.end_headers()
                    with open(APK_PATH, 'rb') as f:
                        # Write in chunks to handle larger files and disconnects nicely
                        chunk_size = 1024 * 1024
                        while True:
                            chunk = f.read(chunk_size)
                            if not chunk:
                                break
                            self.wfile.write(chunk)
                else:
                    self.send_response(404)
                    self.send_header("Content-Type", "text/plain")
                    self.end_headers()
                    self.wfile.write(b"Error: APK file not found on server. Make sure gradle :app:assembleDebug completed successfully.")
            else:
                self.send_response(404)
                self.send_header("Content-Type", "text/plain")
                self.end_headers()
                self.wfile.write(b"404 Not Found")
        except Exception as e:
            # Silence client disconnect errors (BrokenPipeError / ConnectionResetError)
            pass

    # Suppress request logging to keep console clean
    def log_message(self, format, *args):
        pass

def run():
    socketserver.TCPServer.allow_reuse_address = True
    with socketserver.TCPServer(("", PORT), APKHTTPRequestHandler) as httpd:
        print(f"Serving APK downloader web portal on port {PORT}...")
        try:
            httpd.serve_forever()
        except KeyboardInterrupt:
            pass

if __name__ == '__main__':
    run()
