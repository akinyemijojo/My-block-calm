import http.server
import json
import os
import re
import socketserver
import time
import urllib.error
import urllib.request

PORT = int(os.environ.get('PORT', 3000))
BASE_DIR = os.path.dirname(os.path.abspath(__file__))
INDEX_FILE = os.path.join(BASE_DIR, 'index.html')
LOGIN_FILE = os.path.join(BASE_DIR, 'login', 'index.html')
PRICING_FILE = os.path.join(BASE_DIR, 'pricing', 'index.html')
NEWSLETTER_FILE = os.path.join(BASE_DIR, 'newsletter', 'index.html')
PRIVACY_FILE = os.path.join(BASE_DIR, 'privacy', 'index.html')
TERMS_FILE = os.path.join(BASE_DIR, 'terms', 'index.html')
LOCAL_APK_FILE = os.path.join(BASE_DIR, 'app-debug.apk')
APK_FILE = os.path.abspath(os.path.join(BASE_DIR, '..', 'APK_DOWNLOAD', 'app-debug.apk'))
FALLBACK_APK_FILE = os.path.abspath(os.path.join(BASE_DIR, '..', '.build-outputs', 'app-debug.apk'))
ENV_FILE = os.path.abspath(os.path.join(BASE_DIR, '..', '.env'))

FIREBASE_PROJECT_ID = 'block-60f36'
FIREBASE_API_KEY = os.environ.get('FIREBASE_WEB_API_KEY', 'AIzaSyBxH-y_Qaqfy8GLB9AW72ObsHFr6cj1EcY')
FIREBASE_APP_ID = os.environ.get('FIREBASE_APP_ID', '1:751288838716:android:c35766a68663b978383139')
_APPCHECK_CACHE = {'token': '', 'expires_at': 0.0}


def _read_server_secret(name):
    val = (os.environ.get(name) or '').strip()
    if val and val != 'configure_in_secrets':
        return val
    if os.path.exists(ENV_FILE):
        try:
            with open(ENV_FILE, 'r', encoding='utf-8') as f:
                for raw in f:
                    line = raw.strip()
                    if not line or line.startswith('#') or '=' not in line:
                        continue
                    k, v = line.split('=', 1)
                    if k.strip() == name:
                        cleaned = v.strip().strip('"').strip("'")
                        if cleaned and cleaned != 'configure_in_secrets':
                            return cleaned
        except Exception:
            pass
    return ''


def _verify_firebase_user(auth_header):
    if not auth_header or not auth_header.startswith('Bearer '):
        return False
    id_token = auth_header[7:].strip()
    if len(id_token) < 20:
        return False
    req = urllib.request.Request(
        f'https://identitytoolkit.googleapis.com/v1/accounts:lookup?key={FIREBASE_API_KEY}',
        data=json.dumps({'idToken': id_token}).encode('utf-8'),
        headers={'Content-Type': 'application/json'},
        method='POST',
    )
    try:
        with urllib.request.urlopen(req, timeout=10) as resp:
            data = json.loads(resp.read().decode('utf-8'))
            users = data.get('users') or []
            return bool(users and users[0].get('localId'))
    except Exception:
        return False


def _get_appcheck_token(debug_token):
    now = time.time()
    if _APPCHECK_CACHE['token'] and now < _APPCHECK_CACHE['expires_at'] - 120:
        return _APPCHECK_CACHE['token']
    req = urllib.request.Request(
        f'https://firebaseappcheck.googleapis.com/v1/projects/{FIREBASE_PROJECT_ID}/apps/{FIREBASE_APP_ID}:exchangeDebugToken?key={FIREBASE_API_KEY}',
        data=json.dumps({'debugToken': debug_token}).encode('utf-8'),
        headers={'Content-Type': 'application/json'},
        method='POST',
    )
    with urllib.request.urlopen(req, timeout=12) as resp:
        data = json.loads(resp.read().decode('utf-8'))
        ttl_str = str(data.get('ttl', '3600s'))
        m = re.search(r'\d+', ttl_str)
        ttl_sec = int(m.group(0)) if m else 3600
        _APPCHECK_CACHE['token'] = data['token']
        _APPCHECK_CACHE['expires_at'] = now + ttl_sec
        return data['token']


def _with_thinking_config(body, model, is_voice_turn=False):
    cloned = json.loads(json.dumps(body or {}))
    gc = cloned.setdefault('generationConfig', {})
    if 'hydrogen' in model or '3.8' in model:
        if is_voice_turn or 'thinkingConfig' not in gc:
            gc['thinkingConfig'] = {'thinkingLevel': 'LOW'}
    elif '3.5-flash-lite' in model:
        gc['thinkingConfig'] = {'thinkingLevel': 'MINIMAL'}
    elif '2.5-flash' in model and is_voice_turn:
        gc['thinkingConfig'] = {'thinkingBudget': 0}
    else:
        gc.pop('thinkingConfig', None)
    return cloned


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
        <li><strong>iPhone / iPad:</strong> iOS cannot install Android <code>.apk</code> files directly — <a href="/webapp/?install=1" style="color:#2563EB;font-weight:700;">open the Web App</a> right in Safari (Add to Home Screen) or subscribe to <a href="/newsletter" style="color:#2563EB;font-weight:700;">Newsletter &amp; Release Updates</a>.</li>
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

    def _send_json(self, code, obj):
        body = json.dumps(obj).encode('utf-8')
        self.send_response(code)
        self.send_header('Content-Type', 'application/json; charset=utf-8')
        self.send_header('Cache-Control', 'no-store')
        self.send_header('Content-Length', str(len(body)))
        self.end_headers()
        self.wfile.write(body)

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

    def do_POST(self):
        if self._clean_path() != '/api/ai':
            self.send_error(404, 'Not Found')
            return

        gemini_key = _read_server_secret('GEMINI_API_KEY')
        debug_tok = _read_server_secret('FIREBASE_APPCHECK_DEBUG_TOKEN')
        if not gemini_key and not debug_tok:
            self._send_json(503, {'error': 'NO_SERVER_AI_CREDENTIALS'})
            return

        if not _verify_firebase_user(self.headers.get('Authorization', '')):
            self._send_json(401, {'error': 'UNAUTHENTICATED'})
            return

        try:
            length = int(self.headers.get('Content-Length', '0'))
            payload = json.loads(self.rfile.read(length).decode('utf-8'))
        except Exception:
            self._send_json(400, {'error': 'BAD_REQUEST'})
            return

        stream = bool(payload.get('stream'))
        is_voice_turn = bool(payload.get('isVoiceTurn'))
        action = 'streamGenerateContent?alt=sse' if stream else 'generateContent'
        base_body = payload.get('body') or {}

        def _send_upstream_response(resp, model_name):
            if stream:
                self.send_response(200)
                self.send_header('Content-Type', 'text/event-stream; charset=utf-8')
                self.send_header('X-BM-Model', model_name)
                self.send_header('X-Accel-Buffering', 'no')
                self.send_header('Cache-Control', 'no-store')
                self.send_header('Connection', 'close')
                self.end_headers()
                try:
                    while True:
                        chunk = resp.readline()
                        if not chunk:
                            break
                        self.wfile.write(chunk)
                        self.wfile.flush()
                except (BrokenPipeError, ConnectionResetError):
                    pass
                self.close_connection = True
            else:
                raw = resp.read()
                self.send_response(200)
                self.send_header('Content-Type', 'application/json; charset=utf-8')
                self.send_header('X-BM-Model', model_name)
                self.send_header('Cache-Control', 'no-store')
                self.send_header('Content-Length', str(len(raw)))
                self.end_headers()
                self.wfile.write(raw)

        try:
            timeout_sec = 20 if is_voice_turn else (60 if stream else 50)
            if debug_tok:
                ac_tok = _get_appcheck_token(debug_tok)
                last_code, last_msg = 502, ''
                ai_models = ('gemini-3.5-flash-lite', 'gemini-4-hydrogen', 'gemini-3.8-flash') if is_voice_turn else ('gemini-4-hydrogen', 'gemini-3.8-flash', 'gemini-3.5-flash-lite')
                for model in ai_models:
                    m_body = _with_thinking_config(base_body, model, is_voice_turn)
                    url = f'https://firebasevertexai.googleapis.com/v1beta/projects/{FIREBASE_PROJECT_ID}/models/{model}:{action}'
                    headers = {
                        'Content-Type': 'application/json',
                        'x-goog-api-key': FIREBASE_API_KEY,
                        'X-Firebase-AppId': FIREBASE_APP_ID,
                        'X-Firebase-AppCheck': ac_tok,
                    }
                    try:
                        req = urllib.request.Request(url, data=json.dumps(m_body).encode('utf-8'), headers=headers, method='POST')
                        with urllib.request.urlopen(req, timeout=timeout_sec) as resp:
                            _send_upstream_response(resp, model)
                            return
                    except urllib.error.HTTPError as e:
                        last_code = e.code
                        last_msg = e.read().decode('utf-8', errors='ignore')[:240]
                        if last_code == 400 and (m_body.get('generationConfig') or {}).get('responseSchema'):
                            gc = m_body.setdefault('generationConfig', {})
                            gc.pop('responseSchema', None)
                            gc.setdefault('responseMimeType', 'application/json')
                            try:
                                req2 = urllib.request.Request(url, data=json.dumps(m_body).encode('utf-8'), headers=headers, method='POST')
                                with urllib.request.urlopen(req2, timeout=timeout_sec) as resp2:
                                    _send_upstream_response(resp2, model)
                                    return
                            except Exception:
                                pass
                    except Exception as exc:
                        last_code = 504
                        last_msg = str(exc)[:240]
                if not gemini_key:
                    self._send_json(last_code, {'error': f'AI service HTTP {last_code}', 'detail': last_msg})
                    return

            if gemini_key:
                last_code, last_msg = 502, ''
                direct_models = ('gemini-2.5-flash-lite', 'gemini-2.5-flash', 'gemini-2.0-flash') if is_voice_turn else ('gemini-2.5-flash', 'gemini-2.5-flash-lite', 'gemini-2.0-flash')
                for model in direct_models:
                    sep = '&' if '?' in action else '?'
                    url = f'https://generativelanguage.googleapis.com/v1beta/models/{model}:{action}{sep}key={gemini_key}'
                    m_body = _with_thinking_config(base_body, model, is_voice_turn)
                    try:
                        req = urllib.request.Request(url, data=json.dumps(m_body).encode('utf-8'), headers={'Content-Type': 'application/json'}, method='POST')
                        with urllib.request.urlopen(req, timeout=timeout_sec) as resp:
                            _send_upstream_response(resp, model)
                            return
                    except urllib.error.HTTPError as e:
                        last_code = e.code
                        last_msg = e.read().decode('utf-8', errors='ignore')[:240]
                        if last_code == 400 and (m_body.get('generationConfig') or {}).get('responseSchema'):
                            gc = m_body.setdefault('generationConfig', {})
                            gc.pop('responseSchema', None)
                            gc.setdefault('responseMimeType', 'application/json')
                            try:
                                req2 = urllib.request.Request(url, data=json.dumps(m_body).encode('utf-8'), headers={'Content-Type': 'application/json'}, method='POST')
                                with urllib.request.urlopen(req2, timeout=timeout_sec) as resp2:
                                    _send_upstream_response(resp2, model)
                                    return
                            except Exception:
                                pass
                    except Exception as exc:
                        last_code = 504
                        last_msg = str(exc)[:240]
                self._send_json(last_code, {'error': f'AI service HTTP {last_code}', 'detail': last_msg})
        except Exception as exc:
            self._send_json(502, {'error': str(exc)})

    def do_HEAD(self):
        try:
            req_path = self._clean_path()
            if req_path in ('/', '/index.html'):
                if os.path.exists(INDEX_FILE):
                    self._send_html_headers(os.path.getsize(INDEX_FILE))
                else:
                    self.send_error(404, 'Landing Page Not Found')
            elif req_path in ('/login', '/login/', '/login/index.html'):
                if os.path.exists(LOGIN_FILE):
                    self._send_html_headers(os.path.getsize(LOGIN_FILE))
                else:
                    self.send_error(404, 'Login Page Not Found')
            elif req_path in ('/pricing', '/pricing/', '/pricing/index.html'):
                if os.path.exists(PRICING_FILE):
                    self._send_html_headers(os.path.getsize(PRICING_FILE))
                else:
                    self.send_error(404, 'Pricing Page Not Found')
            elif req_path in ('/newsletter', '/newsletter/', '/newsletter/index.html'):
                if os.path.exists(NEWSLETTER_FILE):
                    self._send_html_headers(os.path.getsize(NEWSLETTER_FILE))
                else:
                    self.send_error(404, 'Newsletter Page Not Found')
            elif req_path in ('/privacy', '/privacy/', '/privacy/index.html'):
                if os.path.exists(PRIVACY_FILE):
                    self._send_html_headers(os.path.getsize(PRIVACY_FILE))
                else:
                    self.send_error(404, 'Privacy Page Not Found')
            elif req_path in ('/terms', '/terms/', '/terms/index.html'):
                if os.path.exists(TERMS_FILE):
                    self._send_html_headers(os.path.getsize(TERMS_FILE))
                else:
                    self.send_error(404, 'Terms Page Not Found')
            elif req_path in ('/signup', '/signup/'):
                self.send_response(302)
                self.send_header('Location', '/login?mode=signup')
                self.end_headers()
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
            if req_path == '/api/ai':
                has_key = bool(_read_server_secret('GEMINI_API_KEY'))
                has_ac = bool(_read_server_secret('FIREBASE_APPCHECK_DEBUG_TOKEN'))
                self._send_json(200, {'ok': has_key or has_ac, 'hasGeminiKey': has_key, 'hasAppCheck': has_ac})
            elif req_path in ('/', '/index.html'):
                if os.path.exists(INDEX_FILE):
                    with open(INDEX_FILE, 'rb') as f:
                        content = f.read()
                    self._send_html_headers(len(content))
                    self.wfile.write(content)
                else:
                    self.send_error(404, 'Landing Page Not Found')
            elif req_path in ('/login', '/login/', '/login/index.html'):
                if os.path.exists(LOGIN_FILE):
                    with open(LOGIN_FILE, 'rb') as f:
                        content = f.read()
                    self._send_html_headers(len(content))
                    self.wfile.write(content)
                else:
                    self.send_error(404, 'Login Page Not Found')
            elif req_path in ('/pricing', '/pricing/', '/pricing/index.html'):
                if os.path.exists(PRICING_FILE):
                    with open(PRICING_FILE, 'rb') as f:
                        content = f.read()
                    self._send_html_headers(len(content))
                    self.wfile.write(content)
                else:
                    self.send_error(404, 'Pricing Page Not Found')
            elif req_path in ('/newsletter', '/newsletter/', '/newsletter/index.html'):
                if os.path.exists(NEWSLETTER_FILE):
                    with open(NEWSLETTER_FILE, 'rb') as f:
                        content = f.read()
                    self._send_html_headers(len(content))
                    self.wfile.write(content)
                else:
                    self.send_error(404, 'Newsletter Page Not Found')
            elif req_path in ('/privacy', '/privacy/', '/privacy/index.html'):
                if os.path.exists(PRIVACY_FILE):
                    with open(PRIVACY_FILE, 'rb') as f:
                        content = f.read()
                    self._send_html_headers(len(content))
                    self.wfile.write(content)
                else:
                    self.send_error(404, 'Privacy Page Not Found')
            elif req_path in ('/terms', '/terms/', '/terms/index.html'):
                if os.path.exists(TERMS_FILE):
                    with open(TERMS_FILE, 'rb') as f:
                        content = f.read()
                    self._send_html_headers(len(content))
                    self.wfile.write(content)
                else:
                    self.send_error(404, 'Terms Page Not Found')
            elif req_path in ('/signup', '/signup/'):
                self.send_response(302)
                self.send_header('Location', '/login?mode=signup')
                self.end_headers()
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
