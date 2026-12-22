const FIREBASE_PROJECT_ID = "block-60f36";
const FIREBASE_API_KEY = process.env.FIREBASE_WEB_API_KEY || "AIzaSyBxH-y_Qaqfy8GLB9AW72ObsHFr6cj1EcY";
const FIREBASE_APP_ID = process.env.FIREBASE_APP_ID || "1:751288838716:android:c35766a68663b978383139";

let cachedAppCheck = { token: "", expiresAt: 0 };

async function verifyFirebaseUser(authHeader) {
  if (!authHeader || !authHeader.startsWith("Bearer ")) return null;
  const idToken = authHeader.slice(7).trim();
  if (!idToken || idToken.length < 20) return null;
  const resp = await fetch(`https://identitytoolkit.googleapis.com/v1/accounts:lookup?key=${FIREBASE_API_KEY}`, {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ idToken })
  });
  if (!resp.ok) return null;
  const data = await resp.json();
  const user = data && Array.isArray(data.users) ? data.users[0] : null;
  if (!user || !user.localId) return null;
  return { uid: user.localId, email: user.email || "", idToken };
}

async function getFirebaseAppCheckToken(debugToken) {
  const now = Date.now();
  if (cachedAppCheck.token && now < cachedAppCheck.expiresAt - 120000) {
    return cachedAppCheck.token;
  }
  const resp = await fetch(
    `https://firebaseappcheck.googleapis.com/v1/projects/${FIREBASE_PROJECT_ID}/apps/${FIREBASE_APP_ID}:exchangeDebugToken?key=${FIREBASE_API_KEY}`,
    {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ debugToken })
    }
  );
  if (!resp.ok) {
    const errText = await resp.text().catch(() => "");
    throw new Error(`AppCheck exchange HTTP ${resp.status}: ${errText.slice(0, 160)}`);
  }
  const data = await resp.json();
  const ttlSec = parseInt(String(data.ttl || "3600s").replace(/\D/g, ""), 10) || 3600;
  cachedAppCheck = {
    token: data.token,
    expiresAt: now + ttlSec * 1000
  };
  return data.token;
}

function buildPayloadWithThinking(body, model, isVoiceTurn = false) {
  const cloned = JSON.parse(JSON.stringify(body || {}));
  const gc = (cloned.generationConfig = cloned.generationConfig || {});
  if (model.includes("hydrogen") || model.includes("3.8")) {
    if (!gc.thinkingConfig || isVoiceTurn) gc.thinkingConfig = { thinkingLevel: "LOW" };
  } else if (model.includes("3.5-flash-lite")) {
    gc.thinkingConfig = { thinkingLevel: "MINIMAL" };
  } else if (model.includes("2.5-flash") && isVoiceTurn) {
    gc.thinkingConfig = { thinkingBudget: 0 };
  } else {
    delete gc.thinkingConfig;
  }
  return cloned;
}

module.exports = async function handler(req, res) {
  res.setHeader("Cache-Control", "no-store");
  if (req.method === "OPTIONS") {
    res.status(204).end();
    return;
  }
  const geminiApiKey = (process.env.GEMINI_API_KEY || "").trim();
  const appCheckDebugToken = (process.env.FIREBASE_APPCHECK_DEBUG_TOKEN || "").trim();
  const hasAppCheck = Boolean(appCheckDebugToken && appCheckDebugToken !== "configure_in_secrets");
  if (req.method === "GET") {
    res.status(200).json({
      ok: Boolean(geminiApiKey || hasAppCheck),
      hasGeminiKey: Boolean(geminiApiKey),
      hasAppCheck
    });
    return;
  }
  if (req.method !== "POST") {
    res.status(405).json({ error: "Method not allowed" });
    return;
  }
  if (!geminiApiKey && (!appCheckDebugToken || appCheckDebugToken === "configure_in_secrets")) {
    res.status(503).json({
      error: "NO_SERVER_AI_CREDENTIALS",
      message: "Server AI credentials not configured yet."
    });
    return;
  }

  const verified = await verifyFirebaseUser(req.headers.authorization || "");
  if (!verified) {
    res.status(401).json({ error: "UNAUTHENTICATED", message: "Sign in to Block Master first." });
    return;
  }

  let payload = req.body;
  if (typeof payload === "string") {
    try { payload = JSON.parse(payload); } catch (_) { payload = null; }
  }
  if (!payload || !payload.body) {
    res.status(400).json({ error: "BAD_REQUEST", message: "Missing Gemini request body." });
    return;
  }

  const stream = Boolean(payload.stream);
  const isVoiceTurn = Boolean(payload.isVoiceTurn);
  const action = stream ? "streamGenerateContent?alt=sse" : "generateContent";
  const perModelTimeoutMs = isVoiceTurn ? 20000 : (stream ? 60000 : 50000);

  async function fetchWithTimeout(url, opts, timeoutMs) {
    const ctrl = new AbortController();
    const tid = setTimeout(() => ctrl.abort(), timeoutMs);
    try {
      return await fetch(url, { ...opts, signal: ctrl.signal });
    } finally {
      clearTimeout(tid);
    }
  }

  try {
    if (appCheckDebugToken && appCheckDebugToken !== "configure_in_secrets") {
      const appCheckToken = await getFirebaseAppCheckToken(appCheckDebugToken);
      const models = isVoiceTurn
        ? ["gemini-3.5-flash-lite", "gemini-4-hydrogen", "gemini-3.8-flash"]
        : ["gemini-4-hydrogen", "gemini-3.8-flash", "gemini-3.5-flash-lite"];
      let lastStatus = 502;
      let lastDetail = "";

      for (const model of models) {
        const modelBody = buildPayloadWithThinking(payload.body, model, isVoiceTurn);
        const url = `https://firebasevertexai.googleapis.com/v1beta/projects/${FIREBASE_PROJECT_ID}/models/${model}:${action}`;
        const reqHeaders = {
          "Content-Type": "application/json",
          "x-goog-api-key": FIREBASE_API_KEY,
          "X-Firebase-AppId": FIREBASE_APP_ID,
          "X-Firebase-AppCheck": appCheckToken
        };
        let upstream;
        try {
          upstream = await fetchWithTimeout(url, {
            method: "POST",
            headers: reqHeaders,
            body: JSON.stringify(modelBody)
          }, perModelTimeoutMs);

          if (upstream.status === 400 && modelBody.generationConfig?.responseSchema) {
            delete modelBody.generationConfig.responseSchema;
            modelBody.generationConfig.responseMimeType = modelBody.generationConfig.responseMimeType || "application/json";
            upstream = await fetchWithTimeout(url, {
              method: "POST",
              headers: reqHeaders,
              body: JSON.stringify(modelBody)
            }, perModelTimeoutMs);
          }
        } catch (fetchErr) {
          lastStatus = 504;
          lastDetail = fetchErr?.name === "AbortError" ? `${model} timed out` : String(fetchErr?.message || fetchErr);
          continue;
        }

        if (upstream.ok) {
          res.setHeader("X-BM-Model", model);
          if (stream) {
            res.status(200);
            res.setHeader("Content-Type", "text/event-stream; charset=utf-8");
            res.setHeader("X-Accel-Buffering", "no");
            if (typeof res.flushHeaders === "function") res.flushHeaders();
            const reader = upstream.body.getReader();
            while (true) {
              const { value, done } = await reader.read();
              if (done) break;
              res.write(Buffer.from(value));
            }
            res.end();
            return;
          }
          const jsonText = await upstream.text();
          res.status(200).setHeader("Content-Type", "application/json").send(jsonText);
          return;
        }
        lastStatus = upstream.status;
        lastDetail = await upstream.text().catch(() => "");
      }

      if (!geminiApiKey) {
        res.status(lastStatus).json({ error: `AI service HTTP ${lastStatus}`, detail: lastDetail.slice(0, 300) });
        return;
      }
    }

    if (geminiApiKey) {
      const models = isVoiceTurn
        ? ["gemini-2.5-flash-lite", "gemini-2.5-flash", "gemini-2.0-flash"]
        : ["gemini-2.5-flash", "gemini-2.5-flash-lite", "gemini-2.0-flash"];
      let lastStatus = 502;
      let lastDetail = "";
      for (const model of models) {
        const sep = action.includes("?") ? "&" : "?";
        const url = `https://generativelanguage.googleapis.com/v1beta/models/${model}:${action}${sep}key=${encodeURIComponent(geminiApiKey)}`;
        const cleanBody = buildPayloadWithThinking(payload.body, model, isVoiceTurn);
        let upstream;
        try {
          upstream = await fetchWithTimeout(url, {
            method: "POST",
            headers: { "Content-Type": "application/json" },
            body: JSON.stringify(cleanBody)
          }, perModelTimeoutMs);
          if (upstream.status === 400 && cleanBody.generationConfig?.responseSchema) {
            delete cleanBody.generationConfig.responseSchema;
            cleanBody.generationConfig.responseMimeType = cleanBody.generationConfig.responseMimeType || "application/json";
            upstream = await fetchWithTimeout(url, {
              method: "POST",
              headers: { "Content-Type": "application/json" },
              body: JSON.stringify(cleanBody)
            }, perModelTimeoutMs);
          }
        } catch (fetchErr) {
          lastStatus = 504;
          lastDetail = fetchErr?.name === "AbortError" ? `${model} timed out` : String(fetchErr?.message || fetchErr);
          continue;
        }
        if (upstream.ok) {
          res.setHeader("X-BM-Model", model);
          if (stream) {
            res.status(200);
            res.setHeader("Content-Type", "text/event-stream; charset=utf-8");
            res.setHeader("X-Accel-Buffering", "no");
            if (typeof res.flushHeaders === "function") res.flushHeaders();
            const reader = upstream.body.getReader();
            while (true) {
              const { value, done } = await reader.read();
              if (done) break;
              res.write(Buffer.from(value));
            }
            res.end();
            return;
          }
          const jsonText = await upstream.text();
          res.status(200).setHeader("Content-Type", "application/json").send(jsonText);
          return;
        }
        lastStatus = upstream.status;
        lastDetail = await upstream.text().catch(() => "");
      }
      res.status(lastStatus).json({ error: `AI service HTTP ${lastStatus}`, detail: lastDetail.slice(0, 300) });
    }
  } catch (err) {
    res.status(502).json({ error: err.message || "AI proxy failure" });
  }
};
