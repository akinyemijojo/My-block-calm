const crypto = require("node:crypto");

const FIREBASE_PROJECT_ID = "block-60f36";
const FIRESTORE_DB_ID = "ai-studio-android-blockmas-b5a6aa20-c56e-4fba-a695-fbdad94e422b";
const FIREBASE_WEB_API_KEY = process.env.FIREBASE_WEB_API_KEY || "AIzaSyBxH-y_Qaqfy8GLB9AW72ObsHFr6cj1EcY";
const DAY_MILLIS = 86_400_000;

const PLANS = {
  weekly: {
    id: "weekly",
    label: "Weekly Pro",
    usdCents: 100,
    usdDisplay: "$1.00",
    naira: 500,
    ngnFallbackKobo: 150000,
    days: 7
  },
  monthly: {
    id: "monthly",
    label: "Monthly Pro",
    usdCents: 200,
    usdDisplay: "$2.00",
    naira: 1500,
    ngnFallbackKobo: 300000,
    days: 30
  },
  yearly: {
    id: "yearly",
    label: "Yearly Pro",
    usdCents: 1500,
    usdDisplay: "$15.00",
    naira: 15000,
    ngnFallbackKobo: 2250000,
    days: 365
  }
};

let cachedGoogleToken = { token: "", expiresAtMs: 0 };

function escapeHtml(value) {
  return String(value == null ? "" : value)
    .replace(/&/g, "&amp;")
    .replace(/</g, "&lt;")
    .replace(/>/g, "&gt;")
    .replace(/"/g, "&quot;")
    .replace(/'/g, "&#39;");
}

function isValidEmail(email) {
  return typeof email === "string" && /^[^\s@]+@[^\s@]+\.[^\s@]{2,}$/.test(email.trim()) && email.trim().length <= 150;
}

function isValidReference(ref) {
  return typeof ref === "string" && /^[a-zA-Z0-9._-]{6,100}$/.test(ref.trim());
}

function getAllowedOrigin(req) {
  const origin = String(req.headers.origin || "").trim();
  const host = String(req.headers["x-forwarded-host"] || req.headers.host || "").trim();
  if (!origin) return "";
  try {
    const parsed = new URL(origin);
    if (parsed.protocol !== "https:" && parsed.protocol !== "http:") return "";
    if (host && parsed.host === host) return origin;
    if (
      parsed.hostname.endsWith(".vercel.app") ||
      parsed.hostname.endsWith(".github.io") ||
      parsed.hostname === "appassets.androidplatform.net"
    ) return origin;
  } catch (_) {
    return "";
  }
  return "";
}

function applyCorsHeaders(req, res) {
  const allowedOrigin = getAllowedOrigin(req);
  if (allowedOrigin) {
    res.setHeader("Access-Control-Allow-Origin", allowedOrigin);
    res.setHeader("Vary", "Origin");
    res.setHeader("Access-Control-Allow-Methods", "GET, POST, OPTIONS");
    res.setHeader("Access-Control-Allow-Headers", "Content-Type, Authorization");
  }
  res.setHeader("Cache-Control", "no-store");
}

function getBaseUrl(req) {
  const proto = String(req.headers["x-forwarded-proto"] || "https").split(",")[0].trim();
  const host = String(req.headers["x-forwarded-host"] || req.headers.host || "").split(",")[0].trim();
  if (!host) return "";
  return `${proto === "http" ? "http" : "https"}://${host}`;
}

function getServiceAccount() {
  const raw = (process.env.FIREBASE_SERVICE_ACCOUNT_JSON || "").trim();
  if (!raw) throw new Error("FIREBASE_SERVICE_ACCOUNT_JSON is not configured on the server.");
  const sa = JSON.parse(raw);
  if (!sa.client_email || !sa.private_key) {
    throw new Error("FIREBASE_SERVICE_ACCOUNT_JSON is missing client_email or private_key.");
  }
  return {
    ...sa,
    project_id: sa.project_id || FIREBASE_PROJECT_ID,
    private_key: String(sa.private_key).replace(/\\n/g, "\n"),
    token_uri: sa.token_uri || "https://oauth2.googleapis.com/token"
  };
}

function base64UrlEncode(input) {
  return Buffer.from(input)
    .toString("base64")
    .replace(/\+/g, "-")
    .replace(/\//g, "_")
    .replace(/=+$/g, "");
}

async function getGoogleAdminAccessToken() {
  const now = Date.now();
  if (cachedGoogleToken.token && now < cachedGoogleToken.expiresAtMs - 120_000) {
    return cachedGoogleToken.token;
  }
  const sa = getServiceAccount();
  const iat = Math.floor(now / 1000);
  const exp = iat + 3600;
  const header = base64UrlEncode(JSON.stringify({ alg: "RS256", typ: "JWT" }));
  const claimSet = base64UrlEncode(JSON.stringify({
    iss: sa.client_email,
    scope: "https://www.googleapis.com/auth/datastore https://www.googleapis.com/auth/identitytoolkit",
    aud: sa.token_uri,
    iat,
    exp
  }));
  const signingInput = `${header}.${claimSet}`;
  const signer = crypto.createSign("RSA-SHA256");
  signer.update(signingInput);
  signer.end();
  const signature = base64UrlEncode(signer.sign(sa.private_key));
  const assertion = `${signingInput}.${signature}`;

  const tokenResp = await fetch(sa.token_uri, {
    method: "POST",
    headers: { "Content-Type": "application/x-www-form-urlencoded" },
    body: new URLSearchParams({
      grant_type: "urn:ietf:params:oauth:grant-type:jwt-bearer",
      assertion
    }).toString()
  });
  if (!tokenResp.ok) {
    const errText = await tokenResp.text().catch(() => "");
    throw new Error(`Google Admin auth failed (${tokenResp.status}): ${errText.slice(0, 160)}`);
  }
  const data = await tokenResp.json();
  cachedGoogleToken = {
    token: data.access_token,
    expiresAtMs: now + (Number(data.expires_in) || 3600) * 1000
  };
  return cachedGoogleToken.token;
}

async function verifyFirebaseUser(authHeader) {
  if (!authHeader || !authHeader.startsWith("Bearer ")) return null;
  const idToken = authHeader.slice(7).trim();
  if (!idToken || idToken.length < 20) return null;
  const resp = await fetch(`https://identitytoolkit.googleapis.com/v1/accounts:lookup?key=${FIREBASE_WEB_API_KEY}`, {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ idToken })
  });
  if (!resp.ok) return null;
  const data = await resp.json();
  const user = data && Array.isArray(data.users) ? data.users[0] : null;
  if (!user || !user.localId) return null;
  return {
    uid: user.localId,
    email: String(user.email || "").trim(),
    emailVerified: Boolean(user.emailVerified)
  };
}

async function lookupFirebaseUidByEmail(email) {
  const cleanEmail = String(email || "").trim().toLowerCase();
  if (!isValidEmail(cleanEmail)) return null;
  const sa = getServiceAccount();
  const token = await getGoogleAdminAccessToken();
  const resp = await fetch(`https://identitytoolkit.googleapis.com/v1/projects/${sa.project_id}/accounts:lookup`, {
    method: "POST",
    headers: {
      "Content-Type": "application/json",
      Authorization: `Bearer ${token}`
    },
    body: JSON.stringify({ email: [cleanEmail] })
  });
  if (!resp.ok) return null;
  const data = await resp.json();
  const user = data && Array.isArray(data.users) ? data.users[0] : null;
  return user && user.localId ? user.localId : null;
}

function firestoreDocUrl(docPath) {
  const sa = getServiceAccount();
  const encodedPath = docPath.split("/").map((seg) => encodeURIComponent(seg)).join("/");
  return `https://firestore.googleapis.com/v1/projects/${sa.project_id}/databases/${FIRESTORE_DB_ID}/documents/${encodedPath}`;
}

async function getFirestoreDoc(docPath) {
  const token = await getGoogleAdminAccessToken();
  const resp = await fetch(firestoreDocUrl(docPath), {
    method: "GET",
    headers: { Authorization: `Bearer ${token}` }
  });
  if (resp.status === 404) return null;
  if (!resp.ok) {
    const t = await resp.text().catch(() => "");
    throw new Error(`Firestore read failed (${resp.status}): ${t.slice(0, 160)}`);
  }
  return await resp.json();
}

async function setFirestoreDoc(docPath, fields) {
  const token = await getGoogleAdminAccessToken();
  const resp = await fetch(firestoreDocUrl(docPath), {
    method: "PATCH",
    headers: {
      "Content-Type": "application/json",
      Authorization: `Bearer ${token}`
    },
    body: JSON.stringify({ fields })
  });
  if (!resp.ok) {
    const t = await resp.text().catch(() => "");
    throw new Error(`Firestore write failed (${resp.status}): ${t.slice(0, 160)}`);
  }
  return await resp.json();
}

async function queryPendingCreditsByEmail(email) {
  const cleanEmail = String(email || "").trim().toLowerCase();
  if (!isValidEmail(cleanEmail)) return [];
  const sa = getServiceAccount();
  const token = await getGoogleAdminAccessToken();
  const url = `https://firestore.googleapis.com/v1/projects/${sa.project_id}/databases/${FIRESTORE_DB_ID}/documents:runQuery`;
  const resp = await fetch(url, {
    method: "POST",
    headers: {
      "Content-Type": "application/json",
      Authorization: `Bearer ${token}`
    },
    body: JSON.stringify({
      structuredQuery: {
        from: [{ collectionId: "pending_paystack_credits" }],
        where: {
          compositeFilter: {
            op: "AND",
            filters: [
              { fieldFilter: { field: { fieldPath: "emailLower" }, op: "EQUAL", value: { stringValue: cleanEmail } } },
              { fieldFilter: { field: { fieldPath: "claimed" }, op: "EQUAL", value: { booleanValue: false } } }
            ]
          }
        },
        limit: 10
      }
    })
  });
  if (!resp.ok) return [];
  const rows = await resp.json();
  return Array.isArray(rows) ? rows.filter((r) => r && r.document).map((r) => r.document) : [];
}

function readFsString(doc, field) {
  return doc?.fields?.[field]?.stringValue || "";
}
function readFsInt(doc, field) {
  const v = doc?.fields?.[field]?.integerValue;
  return v != null ? parseInt(String(v), 10) : 0;
}
function readFsBoolean(doc, field) {
  return Boolean(doc?.fields?.[field]?.booleanValue);
}

function verifyPaystackSignature(rawBuffer, signatureHeader, secretKey) {
  if (!rawBuffer || !signatureHeader || !secretKey) return false;
  const expectedHex = crypto.createHmac("sha512", secretKey).update(rawBuffer).digest("hex");
  const cleanSig = String(signatureHeader).trim().toLowerCase();
  if (cleanSig.length !== expectedHex.length) return false;
  try {
    return crypto.timingSafeEqual(Buffer.from(cleanSig, "hex"), Buffer.from(expectedHex, "hex"));
  } catch (_) {
    return false;
  }
}

function validatePaymentAmount(tx, plan) {
  if (!tx || tx.status !== "success" || !plan) return false;
  const currency = String(tx.currency || "").toUpperCase();
  const amount = Number(tx.amount || 0);
  if (currency === "USD") {
    return amount >= plan.usdCents;
  }
  if (currency === "NGN") {
    const planCurrency = String(tx.metadata?.planCurrency || "").toUpperCase();
    if (planCurrency === "NGN") {
      return amount >= plan.naira * 100;
    }
    const allowFallback = String(tx.metadata?.allowNgnFallback || "") === "1";
    if (allowFallback) {
      return amount >= plan.ngnFallbackKobo;
    }
  }
  return false;
}

async function callPaystackInitialize({ secretKey, email, plan, callbackUrl, metadata, currency = "USD" }) {
  const requestedCurrency = String(currency || "USD").toUpperCase() === "NGN" ? "NGN" : "USD";
  const buildBody = (curr, amount, channels, meta) => ({
    email,
    amount: String(amount),
    currency: curr,
    callback_url: callbackUrl,
    channels,
    metadata: meta
  });

  if (requestedCurrency === "NGN") {
    const ngnKobo = plan.naira * 100;
    const ngnMeta = { ...metadata, planCurrency: "NGN", requestedNaira: String(plan.naira) };
    const resp = await fetch("https://api.paystack.co/transaction/initialize", {
      method: "POST",
      headers: {
        Authorization: `Bearer ${secretKey}`,
        "Content-Type": "application/json"
      },
      body: JSON.stringify(buildBody("NGN", ngnKobo, ["card", "bank", "bank_transfer", "ussd", "qr", "mobile_money"], ngnMeta))
    });
    const json = await resp.json().catch(() => ({}));
    if (resp.ok && json.status && json.data?.authorization_url) {
      return {
        authorizationUrl: json.data.authorization_url,
        reference: json.data.reference,
        currency: "NGN",
        amountMinor: ngnKobo,
        amountDisplay: `₦${plan.naira.toLocaleString("en-NG")}`,
        fallbackNote: ""
      };
    }
    throw new Error(json.message || `Paystack Naira initialization failed (${resp.status})`);
  }

  let resp = await fetch("https://api.paystack.co/transaction/initialize", {
    method: "POST",
    headers: {
      Authorization: `Bearer ${secretKey}`,
      "Content-Type": "application/json"
    },
    body: JSON.stringify(buildBody("USD", plan.usdCents, ["card", "apple_pay", "bank", "bank_transfer", "ussd", "qr", "mobile_money"], metadata))
  });
  let json = await resp.json().catch(() => ({}));
  if (resp.ok && json.status && json.data?.authorization_url) {
    return {
      authorizationUrl: json.data.authorization_url,
      reference: json.data.reference,
      currency: "USD",
      amountMinor: plan.usdCents,
      amountDisplay: `${plan.usdDisplay} USD`,
      fallbackNote: ""
    };
  }

  const msg = String(json.message || "").toLowerCase();
  const isCurrencyDisabled = resp.status === 400 || msg.includes("currency") || msg.includes("usd");
  if (isCurrencyDisabled) {
    const ngnMetadata = { ...metadata, allowNgnFallback: "1", requestedUsdCents: String(plan.usdCents) };
    resp = await fetch("https://api.paystack.co/transaction/initialize", {
      method: "POST",
      headers: {
        Authorization: `Bearer ${secretKey}`,
        "Content-Type": "application/json"
      },
      body: JSON.stringify(buildBody("NGN", plan.ngnFallbackKobo, ["card", "apple_pay", "bank", "bank_transfer", "ussd", "qr", "mobile_money"], ngnMetadata))
    });
    json = await resp.json().catch(() => ({}));
    if (resp.ok && json.status && json.data?.authorization_url) {
      return {
        authorizationUrl: json.data.authorization_url,
        reference: json.data.reference,
        currency: "NGN",
        amountMinor: plan.ngnFallbackKobo,
        amountDisplay: `₦${(plan.ngnFallbackKobo / 100).toLocaleString("en-NG")} (Intl Card Equivalent of ${plan.usdDisplay})`,
        fallbackNote: "Paystack USD currency is not yet enabled on this merchant profile; international cards are processed seamlessly in NGN equivalent."
      };
    }
  }

  throw new Error(json.message || `Paystack initialization failed (${resp.status})`);
}

async function verifyPaystackTransaction(secretKey, reference) {
  const resp = await fetch(`https://api.paystack.co/transaction/verify/${encodeURIComponent(reference)}`, {
    method: "GET",
    headers: { Authorization: `Bearer ${secretKey}` }
  });
  const json = await resp.json().catch(() => ({}));
  if (!resp.ok || !json.status || !json.data) {
    throw new Error(json.message || `Paystack verification failed (${resp.status})`);
  }
  return json.data;
}

async function creditPaystackTransaction(tx, forcedUid = "") {
  const reference = String(tx.reference || "").trim();
  if (!isValidReference(reference)) {
    throw new Error("Invalid Paystack reference.");
  }

  const planIdRaw = String(tx.metadata?.planId || "monthly").toLowerCase();
  const plan = PLANS[planIdRaw] || PLANS.monthly;
  if (!validatePaymentAmount(tx, plan)) {
    throw new Error(`Transaction ${reference} is not paid for ${plan.label}.`);
  }

  const existingTxDoc = await getFirestoreDoc(`paystack_transactions/${reference}`);
  if (existingTxDoc && readFsBoolean(existingTxDoc, "credited")) {
    const existingUid = readFsString(existingTxDoc, "userId");
    const entDoc = existingUid ? await getFirestoreDoc(`users/${existingUid}/entitlement/current`) : null;
    return {
      credited: true,
      alreadyCredited: true,
      userId: existingUid,
      planId: readFsString(existingTxDoc, "planId") || plan.id,
      expiresAtMs: entDoc ? readFsInt(entDoc, "expiresAtMs") : 0,
      reference
    };
  }

  const customerEmail = String(tx.metadata?.userEmail || tx.customer?.email || "").trim().toLowerCase();
  let targetUid = String(forcedUid || tx.metadata?.userId || "").trim();
  if (!targetUid && customerEmail) {
    targetUid = (await lookupFirebaseUidByEmail(customerEmail)) || "";
  }

  const nowIso = new Date().toISOString();

  if (!targetUid) {
    await setFirestoreDoc(`pending_paystack_credits/${reference}`, {
      emailLower: { stringValue: customerEmail },
      planId: { stringValue: plan.id },
      currency: { stringValue: String(tx.currency || "USD").toUpperCase() },
      amountMinor: { integerValue: String(Math.round(Number(tx.amount || 0))) },
      reference: { stringValue: reference },
      claimed: { booleanValue: false },
      createdAt: { timestampValue: nowIso },
      updatedAt: { timestampValue: nowIso }
    });
    return {
      credited: false,
      pendingClaim: true,
      customerEmail,
      planId: plan.id,
      reference
    };
  }

  const existingEnt = await getFirestoreDoc(`users/${targetUid}/entitlement/current`);
  const prevExpiryMs = existingEnt ? readFsInt(existingEnt, "expiresAtMs") : 0;
  const createdAtField = existingEnt?.fields?.createdAt?.timestampValue
    ? existingEnt.fields.createdAt
    : { timestampValue: nowIso };
  const baseMs = Math.max(Date.now(), prevExpiryMs || 0);
  const newExpiryMs = baseMs + plan.days * DAY_MILLIS;

  await setFirestoreDoc(`users/${targetUid}/entitlement/current`, {
    planId: { stringValue: plan.id },
    amountNaira: { integerValue: String(plan.naira) },
    expiresAtMs: { integerValue: String(newExpiryMs) },
    paymentMethod: { stringValue: "paystack_usd" },
    paymentRef: { stringValue: `PAYSTACK_${reference}`.slice(0, 120) },
    createdAt: createdAtField,
    updatedAt: { timestampValue: nowIso }
  });

  await setFirestoreDoc(`paystack_transactions/${reference}`, {
    credited: { booleanValue: true },
    userId: { stringValue: targetUid },
    userEmail: { stringValue: customerEmail },
    planId: { stringValue: plan.id },
    currency: { stringValue: String(tx.currency || "USD").toUpperCase() },
    amountMinor: { integerValue: String(Math.round(Number(tx.amount || 0))) },
    channel: { stringValue: String(tx.channel || "card") },
    creditedAt: { timestampValue: nowIso }
  });

  return {
    credited: true,
    alreadyCredited: false,
    userId: targetUid,
    planId: plan.id,
    expiresAtMs: newExpiryMs,
    reference
  };
}

async function readRawAndParsedBody(req) {
  if (Buffer.isBuffer(req.body)) {
    const text = req.body.toString("utf8");
    let json = null;
    try { json = JSON.parse(text); } catch (_) {}
    return { rawBuffer: req.body, json };
  }
  if (typeof req.body === "string") {
    const rawBuffer = Buffer.from(req.body, "utf8");
    let json = null;
    try { json = JSON.parse(req.body); } catch (_) {}
    return { rawBuffer, json };
  }
  if (req.body && typeof req.body === "object") {
    const rawBuffer = Buffer.from(JSON.stringify(req.body), "utf8");
    return { rawBuffer, json: req.body };
  }
  const chunks = [];
  for await (const chunk of req) {
    chunks.push(typeof chunk === "string" ? Buffer.from(chunk) : chunk);
  }
  const rawBuffer = Buffer.concat(chunks);
  let json = null;
  try { json = JSON.parse(rawBuffer.toString("utf8")); } catch (_) {}
  return { rawBuffer, json };
}

function renderCallbackHtml({ success, title, subtitle, detail, source, reference }) {
  const safeRef = encodeURIComponent(reference || "");
  const deepLink = `blockmaster://payment-return?reference=${safeRef}`;
  const pwaLink = `/webapp/?payment_ref=${safeRef}`;
  const homeLink = "/";
  const primaryHref = source === "android" ? deepLink : (source === "pwa" ? pwaLink : homeLink);
  const primaryLabel = source === "android"
    ? "Return to Block Master App"
    : (source === "pwa" ? "Return to Block Master Web App" : "Back to Block Master Home");

  return `<!DOCTYPE html>
<html lang="en">
<head>
  <meta charset="UTF-8" />
  <meta name="viewport" content="width=device-width, initial-scale=1.0" />
  <title>${escapeHtml(title)} — Block Master</title>
  <style>
    * { box-sizing: border-box; margin: 0; padding: 0; }
    body {
      font-family: -apple-system, BlinkMacSystemFont, 'Segoe UI', Roboto, sans-serif;
      background: #06080D; color: #F8FAFC; min-height: 100vh;
      display: flex; align-items: center; justify-content: center; padding: 24px;
    }
    .card {
      width: 100%; max-width: 440px; background: #0F172A;
      border: 1px solid ${success ? "rgba(16,185,129,0.5)" : "rgba(59,130,246,0.4)"};
      border-radius: 22px; padding: 28px 22px; text-align: center;
      box-shadow: 0 24px 60px rgba(0,0,0,0.5);
    }
    .pill {
      display: inline-block; padding: 6px 12px; border-radius: 999px; font-size: 12px; font-weight: 800;
      background: ${success ? "rgba(16,185,129,0.16)" : "rgba(245,158,11,0.16)"};
      color: ${success ? "#34D399" : "#FBBF24"}; margin-bottom: 14px;
    }
    h1 { font-size: 22px; font-weight: 800; margin-bottom: 10px; }
    p { font-size: 14px; color: #94A3B8; line-height: 1.55; margin-bottom: 16px; }
    .ref {
      background: rgba(15,23,42,0.8); border: 1px solid #1E293B; border-radius: 12px;
      padding: 10px 12px; font-family: monospace; font-size: 12px; color: #CBD5E1;
      margin-bottom: 18px; word-break: break-all;
    }
    .btn {
      display: block; width: 100%; padding: 14px 16px; border-radius: 14px;
      text-decoration: none; font-weight: 800; font-size: 14px; margin-bottom: 10px;
      background: linear-gradient(135deg, #2563EB, #3B82F6); color: #FFFFFF;
    }
    .btn-alt {
      background: #1E293B; color: #E2E8F0;
    }
  </style>
</head>
<body>
  <div class="card">
    <div class="pill">${success ? "PAYMENT VERIFIED" : "PAYMENT STATUS"}</div>
    <h1>${escapeHtml(title)}</h1>
    <p>${escapeHtml(subtitle)}</p>
    ${detail ? `<p style="font-size:12.5px;color:#CBD5E1;">${escapeHtml(detail)}</p>` : ""}
    ${reference ? `<div class="ref">Reference: ${escapeHtml(reference)}</div>` : ""}
    <a class="btn" href="${escapeHtml(primaryHref)}">${escapeHtml(primaryLabel)}</a>
    ${source !== "pwa" ? `<a class="btn btn-alt" href="${escapeHtml(pwaLink)}">Open Web App (PWA)</a>` : ""}
  </div>
  ${source === "pwa" && success ? `<script>setTimeout(function(){ window.location.replace(${JSON.stringify(pwaLink)}); }, 1400);</script>` : ""}
</body>
</html>`;
}

async function handler(req, res) {
  applyCorsHeaders(req, res);
  if (req.method === "OPTIONS") {
    res.status(204).end();
    return;
  }

  const secretKey = (process.env.PAYSTACK_SECRET_KEY || "").trim();
  const urlObj = new URL(req.url || "/api/paystack", "https://localhost");
  const action = String(req.query?.action || urlObj.searchParams.get("action") || "").trim().toLowerCase();

  if (req.method === "GET") {
    if (action === "config") {
      const hasServiceAccount = Boolean((process.env.FIREBASE_SERVICE_ACCOUNT_JSON || "").trim());
      let serviceAccountValid = false;
      if (hasServiceAccount) {
        try {
          getServiceAccount();
          serviceAccountValid = true;
        } catch (_) {
          serviceAccountValid = false;
        }
      }
      res.status(200).json({
        configured: Boolean(secretKey),
        hasServiceAccount,
        serviceAccountValid,
        plans: Object.values(PLANS).map((p) => ({
          id: p.id,
          label: p.label,
          usdCents: p.usdCents,
          usdDisplay: p.usdDisplay,
          naira: p.naira,
          days: p.days
        }))
      });
      return;
    }

    if (action === "callback") {
      const reference = String(req.query?.reference || req.query?.trxref || urlObj.searchParams.get("reference") || urlObj.searchParams.get("trxref") || "").trim();
      const source = String(req.query?.source || urlObj.searchParams.get("source") || "pwa").trim().toLowerCase();
      if (!secretKey || !isValidReference(reference)) {
        res.status(200).setHeader("Content-Type", "text/html; charset=utf-8").send(renderCallbackHtml({
          success: false,
          title: "Check Your Payment in App",
          subtitle: "Return to Block Master and tap Verify Payment to check your subscription status.",
          detail: "",
          source,
          reference
        }));
        return;
      }

      try {
        const tx = await verifyPaystackTransaction(secretKey, reference);
        if (tx.status === "success") {
          const result = await creditPaystackTransaction(tx);
          res.status(200).setHeader("Content-Type", "text/html; charset=utf-8").send(renderCallbackHtml({
            success: true,
            title: result.pendingClaim ? "Payment Received!" : "Block Master Pro Activated!",
            subtitle: result.pendingClaim
              ? `Payment succeeded for ${result.customerEmail}. Sign into Block Master with that email and your Pro plan unlocks automatically.`
              : `Your ${(PLANS[result.planId] || PLANS.monthly).label} access is now active with zero delay.`,
            detail: "",
            source,
            reference
          }));
          return;
        }
        res.status(200).setHeader("Content-Type", "text/html; charset=utf-8").send(renderCallbackHtml({
          success: false,
          title: "Payment Not Completed",
          subtitle: `Paystack status: ${tx.status || "pending"}. No Pro activation was applied.`,
          detail: "",
          source,
          reference
        }));
        return;
      } catch (err) {
        res.status(200).setHeader("Content-Type", "text/html; charset=utf-8").send(renderCallbackHtml({
          success: false,
          title: "Verification Pending",
          subtitle: "Your payment is completing. Return to the Block Master app and tap Verify Payment.",
          detail: err.message || "",
          source,
          reference
        }));
        return;
      }
    }

    res.status(400).json({ error: "Unsupported GET action" });
    return;
  }

  if (req.method !== "POST") {
    res.status(405).json({ error: "Method not allowed" });
    return;
  }

  if (!secretKey) {
    res.status(503).json({
      error: "PAYSTACK_NOT_CONFIGURED",
      message: "PAYSTACK_SECRET_KEY is not configured in Vercel environment variables yet."
    });
    return;
  }

  const { rawBuffer, json: body } = await readRawAndParsedBody(req);

  if (action === "webhook") {
    const signature = req.headers["x-paystack-signature"];
    if (!verifyPaystackSignature(rawBuffer, signature, secretKey)) {
      res.status(401).json({ error: "INVALID_SIGNATURE" });
      return;
    }
    try {
      if (body && body.event === "charge.success" && body.data?.reference && isValidReference(body.data.reference)) {
        const verifiedTx = await verifyPaystackTransaction(secretKey, body.data.reference);
        if (verifiedTx.status === "success") {
          await creditPaystackTransaction(verifiedTx);
        }
      }
      res.status(200).json({ received: true });
    } catch (err) {
      res.status(500).json({ error: err.message || "Webhook processing failed" });
    }
    return;
  }

  if (action === "initialize") {
    const verified = await verifyFirebaseUser(req.headers.authorization || "");
    if (!verified || !verified.email) {
      res.status(401).json({ error: "UNAUTHENTICATED", message: "Sign in to Block Master first." });
      return;
    }
    const planId = String(body?.planId || "monthly").toLowerCase();
    const plan = PLANS[planId];
    if (!plan) {
      res.status(400).json({ error: "INVALID_PLAN", message: "Choose weekly, monthly, or yearly." });
      return;
    }
    const source = ["android", "pwa", "landing", "pricing_page"].includes(String(body?.source || "")) ? body.source : "pwa";
    const currency = String(body?.currency || "USD").toUpperCase() === "NGN" ? "NGN" : "USD";
    const baseUrl = getBaseUrl(req);
    const callbackUrl = baseUrl ? `${baseUrl}/api/paystack?action=callback&source=${encodeURIComponent(source)}` : undefined;

    try {
      const initResult = await callPaystackInitialize({
        secretKey,
        email: verified.email,
        plan,
        currency,
        callbackUrl,
        metadata: {
          userId: verified.uid,
          userEmail: verified.email,
          planId: plan.id,
          source
        }
      });
      res.status(200).json({
        ...initResult,
        planId: plan.id,
        planLabel: plan.label
      });
    } catch (err) {
      res.status(502).json({ error: "PAYSTACK_INIT_FAILED", message: err.message || "Could not start Paystack checkout." });
    }
    return;
  }

  if (action === "initialize_guest") {
    const email = String(body?.email || "").trim().toLowerCase();
    if (!isValidEmail(email)) {
      res.status(400).json({ error: "INVALID_EMAIL", message: "Enter your valid Block Master sign-in email address." });
      return;
    }
    const planId = String(body?.planId || "monthly").toLowerCase();
    const plan = PLANS[planId];
    if (!plan) {
      res.status(400).json({ error: "INVALID_PLAN", message: "Choose weekly, monthly, or yearly." });
      return;
    }
    const source = ["landing", "pricing_page"].includes(String(body?.source || "")) ? body.source : "landing";
    const currency = String(body?.currency || "USD").toUpperCase() === "NGN" ? "NGN" : "USD";
    const baseUrl = getBaseUrl(req);
    const callbackUrl = baseUrl ? `${baseUrl}/api/paystack?action=callback&source=${encodeURIComponent(source)}` : undefined;
    try {
      const initResult = await callPaystackInitialize({
        secretKey,
        email,
        plan,
        currency,
        callbackUrl,
        metadata: {
          userId: "",
          userEmail: email,
          planId: plan.id,
          source
        }
      });
      res.status(200).json({
        ...initResult,
        planId: plan.id,
        planLabel: plan.label
      });
    } catch (err) {
      res.status(502).json({ error: "PAYSTACK_INIT_FAILED", message: err.message || "Could not start Paystack checkout." });
    }
    return;
  }

  if (action === "verify") {
    const verified = await verifyFirebaseUser(req.headers.authorization || "");
    if (!verified) {
      res.status(401).json({ error: "UNAUTHENTICATED", message: "Sign in to verify payment." });
      return;
    }
    const reference = String(body?.reference || "").trim();
    if (!isValidReference(reference)) {
      res.status(400).json({ error: "INVALID_REFERENCE", message: "Provide a valid Paystack transaction reference." });
      return;
    }
    try {
      const tx = await verifyPaystackTransaction(secretKey, reference);
      if (tx.status !== "success") {
        res.status(200).json({
          verified: false,
          status: tx.status || "pending",
          message: `Payment status is currently '${tx.status || "pending"}'.`
        });
        return;
      }
      const metaUid = String(tx.metadata?.userId || "").trim();
      const txEmail = String(tx.metadata?.userEmail || tx.customer?.email || "").trim().toLowerCase();
      const uidMatches = metaUid && metaUid === verified.uid;
      const emailMatches = verified.emailVerified && verified.email && txEmail === verified.email.toLowerCase();
      if (!uidMatches && !emailMatches) {
        res.status(403).json({
          error: "OWNERSHIP_MISMATCH",
          message: "This payment reference belongs to another email account."
        });
        return;
      }
      const creditResult = await creditPaystackTransaction(tx, verified.uid);
      res.status(200).json({
        verified: true,
        ...creditResult,
        message: "Payment verified! Block Master Pro is now active."
      });
    } catch (err) {
      res.status(502).json({ error: "VERIFY_FAILED", message: err.message || "Payment verification failed." });
    }
    return;
  }

  if (action === "verify_guest") {
    const reference = String(body?.reference || "").trim();
    if (!isValidReference(reference)) {
      res.status(400).json({ error: "INVALID_REFERENCE", message: "Provide a valid Paystack transaction reference." });
      return;
    }
    try {
      const tx = await verifyPaystackTransaction(secretKey, reference);
      if (tx.status !== "success") {
        res.status(200).json({
          verified: false,
          status: tx.status || "pending",
          message: `Payment status is '${tx.status || "pending"}'. Finish checkout in the Paystack window first.`
        });
        return;
      }
      const creditResult = await creditPaystackTransaction(tx);
      res.status(200).json({
        verified: true,
        planId: creditResult.planId,
        pendingClaim: Boolean(creditResult.pendingClaim),
        reference,
        message: creditResult.pendingClaim
          ? "Payment verified! Sign in to the Block Master app or Web App with the email you entered to unlock Pro automatically."
          : "Payment verified! Block Master Pro is now unlocked on your account."
      });
    } catch (err) {
      res.status(502).json({ error: "VERIFY_FAILED", message: err.message || "Payment verification failed." });
    }
    return;
  }

  if (action === "claim") {
    const verified = await verifyFirebaseUser(req.headers.authorization || "");
    if (!verified || !verified.email || !verified.emailVerified) {
      res.status(200).json({ claimedCount: 0 });
      return;
    }
    try {
      const pendingDocs = await queryPendingCreditsByEmail(verified.email);
      let claimedCount = 0;
      let latestPlanId = "";
      let latestExpiresAtMs = 0;
      for (const doc of pendingDocs) {
        const ref = readFsString(doc, "reference");
        if (!isValidReference(ref)) continue;
        const tx = await verifyPaystackTransaction(secretKey, ref);
        if (tx.status === "success") {
          const resCredit = await creditPaystackTransaction(tx, verified.uid);
          if (resCredit.credited) {
            await setFirestoreDoc(`pending_paystack_credits/${ref}`, {
              ...doc.fields,
              claimed: { booleanValue: true },
              claimedByUid: { stringValue: verified.uid },
              updatedAt: { timestampValue: new Date().toISOString() }
            });
            claimedCount += 1;
            latestPlanId = resCredit.planId;
            latestExpiresAtMs = resCredit.expiresAtMs;
          }
        }
      }
      res.status(200).json({ claimedCount, planId: latestPlanId, expiresAtMs: latestExpiresAtMs });
    } catch (err) {
      res.status(500).json({ error: err.message || "Claim check failed" });
    }
    return;
  }

  res.status(400).json({ error: "UNKNOWN_ACTION" });
}

handler._internals = {
  PLANS,
  escapeHtml,
  isValidEmail,
  isValidReference,
  verifyPaystackSignature,
  validatePaymentAmount
};

module.exports = handler;
