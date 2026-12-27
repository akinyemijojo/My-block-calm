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
  const reqOrigin = String(req.headers.origin || "").trim();
  if (reqOrigin) {
    try {
      const parsed = new URL(reqOrigin);
      if (
        parsed.protocol === "https:" &&
        (parsed.hostname.endsWith(".vercel.app") || parsed.hostname === "appassets.androidplatform.net")
      ) {
        res.setHeader("Access-Control-Allow-Origin", reqOrigin);
        res.setHeader("Vary", "Origin");
        res.setHeader("Access-Control-Allow-Methods", "GET, POST, OPTIONS");
        res.setHeader("Access-Control-Allow-Headers", "Content-Type, Authorization");
      }
    } catch (_) {}
  }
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
  const isExtraction = Boolean(payload.isExtraction);
  const action = stream ? "streamGenerateContent?alt=sse" : "generateContent";
  const hasBothTiers = Boolean(geminiApiKey && appCheckDebugToken && appCheckDebugToken !== "configure_in_secrets");
  const requestStartedAt = Date.now();
  const totalBudgetMs = isVoiceTurn ? 38000 : 54000;
  const perModelTimeoutMs = isVoiceTurn
    ? (hasBothTiers ? 11000 : 16000)
    : isExtraction
      ? (hasBothTiers ? 18000 : 24000)
      : (hasBothTiers ? 22000 : 28000);
  const firebaseTierBudgetMs = hasBothTiers
    ? (isVoiceTurn ? 20000 : 30000)
    : totalBudgetMs;
  let clientClosed = false;
  req.on("close", () => {
    if (!res.writableEnded) clientClosed = true;
  });

  function remainingMs() {
    return Math.max(0, totalBudgetMs - (Date.now() - requestStartedAt));
  }

  function firebaseRemainingMs() {
    return Math.max(0, Math.min(remainingMs(), firebaseTierBudgetMs - (Date.now() - requestStartedAt)));
  }

  async function fetchWithTimeout(url, opts, timeoutMs) {
    const ctrl = new AbortController();
    const tid = setTimeout(() => ctrl.abort(), timeoutMs);
    try {
      return await fetch(url, { ...opts, signal: ctrl.signal });
    } finally {
      clearTimeout(tid);
    }
  }

  async function pipeUpstreamSse(upstream, model) {
    res.setHeader("X-BM-Model", model);
    res.status(200);
    res.setHeader("Content-Type", "text/event-stream; charset=utf-8");
    res.setHeader("X-Accel-Buffering", "no");
    res.setHeader("Connection", "keep-alive");
    if (typeof res.flushHeaders === "function") res.flushHeaders();
    const reader = upstream.body?.getReader?.();
    if (!reader) {
      res.end();
      return;
    }
    try {
      while (!clientClosed) {
        const readTimeout = Math.max(3000, Math.min(25000, remainingMs() || 5000));
        let timerId = 0;
        const chunk = await Promise.race([
          reader.read(),
          new Promise((_, reject) => {
            timerId = setTimeout(() => reject(new Error("STREAM_IDLE_TIMEOUT")), readTimeout);
          })
        ]).finally(() => {
          if (timerId) clearTimeout(timerId);
        });
        if (!chunk || chunk.done) break;
        if (chunk.value && !clientClosed && !res.writableEnded) {
          res.write(Buffer.from(chunk.value));
        }
      }
    } catch (_) {
      // Stop cleanly so the client keeps any text already streamed
    } finally {
      try { await reader.cancel(); } catch (_) {}
      try { reader.releaseLock?.(); } catch (_) {}
      if (!res.writableEnded) res.end();
    }
  }

  try {
    if (appCheckDebugToken && appCheckDebugToken !== "configure_in_secrets") {
      let appCheckToken = "";
      try {
        appCheckToken = await getFirebaseAppCheckToken(appCheckDebugToken);
      } catch (acErr) {
        if (!geminiApiKey) throw acErr;
      }
      const models = isVoiceTurn
        ? ["gemini-3.5-flash-lite", "gemini-4-hydrogen", "gemini-3.8-flash"]
        : isExtraction
          ? ["gemini-4-hydrogen", "gemini-3.5-flash-lite"]
          : ["gemini-4-hydrogen", "gemini-3.8-flash", "gemini-3.5-flash-lite"];
      let lastStatus = 502;
      let lastDetail = "";

      if (appCheckToken) for (const model of models) {
        if (clientClosed) return;
        const budgetLeft = firebaseRemainingMs();
        if (budgetLeft < 4000) {
          lastStatus = 504;
          lastDetail = lastDetail || "Primary AI tier budget reached; switching to fallback.";
          break;
        }
        const modelTimeout = Math.min(perModelTimeoutMs, budgetLeft);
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
          }, modelTimeout);

          if (upstream.status === 400 && modelBody.generationConfig?.responseSchema) {
            const retryLeft = firebaseRemainingMs();
            if (retryLeft >= 4000) {
              delete modelBody.generationConfig.responseSchema;
              modelBody.generationConfig.responseMimeType = modelBody.generationConfig.responseMimeType || "application/json";
              upstream = await fetchWithTimeout(url, {
                method: "POST",
                headers: reqHeaders,
                body: JSON.stringify(modelBody)
              }, Math.min(perModelTimeoutMs, retryLeft));
            }
          }
        } catch (fetchErr) {
          lastStatus = 504;
          lastDetail = fetchErr?.name === "AbortError" ? `${model} timed out` : String(fetchErr?.message || fetchErr);
          continue;
        }

        if (upstream.ok) {
          if (stream) {
            await pipeUpstreamSse(upstream, model);
            return;
          }
          res.setHeader("X-BM-Model", model);
          const jsonText = await upstream.text();
          res.status(200).setHeader("Content-Type", "application/json").send(jsonText);
          return;
        }
        lastStatus = upstream.status;
        lastDetail = await upstream.text().catch(() => "");
      }

      if (!geminiApiKey) {
        if (!res.headersSent) {
          res.status(lastStatus).json({ error: `AI service HTTP ${lastStatus}`, detail: lastDetail.slice(0, 300) });
        }
        return;
      }
    }

    if (geminiApiKey) {
      const models = isVoiceTurn
        ? ["gemini-2.5-flash-lite", "gemini-2.5-flash", "gemini-2.0-flash"]
        : isExtraction
          ? ["gemini-2.5-flash", "gemini-2.5-flash-lite"]
          : ["gemini-2.5-flash", "gemini-2.5-flash-lite", "gemini-2.0-flash"];
      let lastStatus = 502;
      let lastDetail = "";
      for (const model of models) {
        if (clientClosed) return;
        const budgetLeft = remainingMs();
        if (budgetLeft < 4000) {
          lastStatus = 504;
          lastDetail = lastDetail || "AI request budget exhausted before response completed.";
          break;
        }
        const modelTimeout = Math.min(isExtraction ? 22000 : perModelTimeoutMs, budgetLeft);
        const sep = action.includes("?") ? "&" : "?";
        const url = `https://generativelanguage.googleapis.com/v1beta/models/${model}:${action}${sep}key=${encodeURIComponent(geminiApiKey)}`;
        const cleanBody = buildPayloadWithThinking(payload.body, model, isVoiceTurn);
        if (isExtraction && model.includes("2.5-flash") && !cleanBody.generationConfig?.thinkingConfig) {
          cleanBody.generationConfig = cleanBody.generationConfig || {};
          cleanBody.generationConfig.thinkingConfig = { thinkingBudget: 1024 };
        }
        let upstream;
        try {
          upstream = await fetchWithTimeout(url, {
            method: "POST",
            headers: { "Content-Type": "application/json" },
            body: JSON.stringify(cleanBody)
          }, modelTimeout);
          if (upstream.status === 400 && cleanBody.generationConfig?.responseSchema) {
            const retryLeft = remainingMs();
            if (retryLeft >= 4000) {
              delete cleanBody.generationConfig.responseSchema;
              cleanBody.generationConfig.responseMimeType = cleanBody.generationConfig.responseMimeType || "application/json";
              upstream = await fetchWithTimeout(url, {
                method: "POST",
                headers: { "Content-Type": "application/json" },
                body: JSON.stringify(cleanBody)
              }, Math.min(isExtraction ? 22000 : perModelTimeoutMs, retryLeft));
            }
          }
        } catch (fetchErr) {
          lastStatus = 504;
          lastDetail = fetchErr?.name === "AbortError" ? `${model} timed out` : String(fetchErr?.message || fetchErr);
          continue;
        }
        if (upstream.ok) {
          if (stream) {
            await pipeUpstreamSse(upstream, model);
            return;
          }
          res.setHeader("X-BM-Model", model);
          const jsonText = await upstream.text();
          res.status(200).setHeader("Content-Type", "application/json").send(jsonText);
          return;
        }
        lastStatus = upstream.status;
        lastDetail = await upstream.text().catch(() => "");
      }
      if (!res.headersSent) {
        res.status(lastStatus).json({ error: `AI service HTTP ${lastStatus}`, detail: lastDetail.slice(0, 300) });
      }
    }
  } catch (err) {
    if (!res.headersSent) {
      res.status(502).json({ error: err.message || "AI proxy failure" });
    } else if (!res.writableEnded) {
      res.end();
    }
  }
};
