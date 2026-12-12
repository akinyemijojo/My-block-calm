const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const USER_A = "user_a_123";
const USER_B = "user_b_456";
const ADMIN_UID = "admin_joseph_080";
const ADMIN_EMAIL = "akinyemijoseph2947080@gmail.com";
const DATE_KEY = "2026-12-10";

const [emulatorHost, emulatorPortStr] = (process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085").split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

before(async () => {
  const rules = fs.readFileSync("./firestore.rules", "utf8");
  testEnv = await initializeTestEnvironment({
    projectId: PROJECT_ID,
    firestore: {
      rules,
      host: emulatorHost,
      port: emulatorPort,
    },
  });
});

after(async () => {
  if (testEnv) {
    await testEnv.cleanup();
  }
});

beforeEach(async () => {
  if (testEnv) {
    await testEnv.clearFirestore();
  }
});

test("Unauthenticated user cannot read or write AI messages or quota", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  await assertFails(unauthDb.collection("users").doc(USER_A).collection("ai_messages").get());
  await assertFails(
    unauthDb.collection("users").doc(USER_A).collection("ai_messages").doc("msg_1").set({
      role: "user",
      text: "Hello",
      seqTimeMs: 1000,
      createdAt: new Date(Date.now() - 1000),
    })
  );
  await assertFails(unauthDb.collection("users").doc(USER_A).collection("ai_quota").doc(DATE_KEY).get());
});

test("Authenticated user can persist, list, and delete own AI messages; cross-user denied", async () => {
  const userADb = testEnv.authenticatedContext(USER_A, { email: "a@example.com", email_verified: true }).firestore();
  const userBDb = testEnv.authenticatedContext(USER_B, { email: "b@example.com", email_verified: true }).firestore();
  const now = new Date(Date.now() - 1000);

  await assertSucceeds(
    userADb.collection("users").doc(USER_A).collection("ai_messages").doc("msg_1").set({
      role: "user",
      text: "How many 9-inch blocks for 10m x 3m?",
      seqTimeMs: 1700000000000,
      createdAt: now,
    })
  );

  await assertSucceeds(
    userADb.collection("users").doc(USER_A).collection("ai_messages").orderBy("createdAt", "asc").get()
  );

  await assertFails(
    userADb.collection("users").doc(USER_A).collection("ai_messages").doc("msg_2").set({
      id: "msg_2",
      role: "user",
      text: "Bad payload",
      seqTimeMs: 1700000000001,
      createdAt: now,
    })
  );

  await assertFails(userBDb.collection("users").doc(USER_A).collection("ai_messages").doc("msg_1").get());
  await assertFails(userBDb.collection("users").doc(USER_A).collection("ai_messages").get());
  await assertFails(userBDb.collection("users").doc(USER_A).collection("ai_messages").doc("msg_1").delete());
  await assertSucceeds(userADb.collection("users").doc(USER_A).collection("ai_messages").doc("msg_1").delete());
});

test("Free user daily AI quota capped at 3 requests/day; cannot self-grant Pro entitlement", async () => {
  const userADb = testEnv.authenticatedContext(USER_A, { email: "regular@example.com", email_verified: true }).firestore();
  const quotaRef = userADb.collection("users").doc(USER_A).collection("ai_quota").doc(DATE_KEY);
  const t0 = new Date(Date.now() - 5000);

  // User cannot grant themselves Pro
  await assertFails(
    userADb.collection("users").doc(USER_A).collection("entitlement").doc("current").set({
      planId: "yearly",
      amountNaira: 15000,
      expiresAtMs: Date.now() + 86400000,
      paymentMethod: "opay_transfer",
      paymentRef: "FAKE_OPAY_123",
      createdAt: t0,
      updatedAt: t0,
    })
  );

  // Regular user cannot alter encrypted OPay billing config
  await assertFails(
    userADb.collection("app_config").doc("billing").set({
      bankName: "OPay",
      maskedAccount: "******5678",
      encryptedPayload: "QUJDREVGR0hJSktMTU5PUFFSU1RVVldYWVo=",
      updatedAt: t0,
    })
  );

  // Requests 1..3 succeed
  await assertSucceeds(
    quotaRef.set({
      dateKey: DATE_KEY,
      requestCount: 1,
      createdAt: t0,
      updatedAt: t0,
    })
  );

  for (let count = 2; count <= 3; count++) {
    await assertSucceeds(
      quotaRef.update({
        requestCount: count,
        updatedAt: new Date(Date.now() - 1000),
      })
    );
  }

  // Request 4 rejected for free user
  await assertFails(
    quotaRef.update({
      requestCount: 4,
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Decrementing or deleting quota rejected
  await assertFails(
    quotaRef.update({
      requestCount: 1,
      updatedAt: new Date(Date.now() - 500),
    })
  );
  await assertFails(quotaRef.delete());
});

test("OPay transfer verification: Admin configures OPay account, approves buyer for Pro only (never admin)", async () => {
  const userADb = testEnv.authenticatedContext(USER_A, { email: "buyer@example.com", email_verified: true }).firestore();
  const userBDb = testEnv.authenticatedContext(USER_B, { email: "other@example.com", email_verified: true }).firestore();
  const adminDb = testEnv.authenticatedContext(ADMIN_UID, { email: ADMIN_EMAIL, email_verified: true }).firestore();
  const t0 = new Date(Date.now() - 5000);

  // Admin publishes AES-256-GCM encrypted OPay receiving details; plaintext rejected
  await assertFails(
    adminDb.collection("app_config").doc("billing").set({
      bankName: "OPay Digital Services Ltd (OPay / Paycom)",
      accountNumber: "8123456789",
      accountName: "Akinyemi Joseph Olusegun",
      whatsappNumber: "+2348123456789",
      updatedAt: t0,
    })
  );
  await assertSucceeds(
    adminDb.collection("app_config").doc("billing").set({
      bankName: "OPay Digital Services Ltd (OPay / Paycom)",
      maskedAccount: "******6789",
      encryptedPayload: "VGhpcyBpcyBhIHZhbGlkIEFFUy0yNTYtR0NNIGVuY3J5cHRlZCBwYXlsb2Fk",
      updatedAt: t0,
    })
  );
  // Verified signed-in user can fetch encrypted envelope; unverified or unauthenticated denied
  await assertSucceeds(userADb.collection("app_config").doc("billing").get());
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  await assertFails(unauthDb.collection("app_config").doc("billing").get());
  const unverifiedDb = testEnv.authenticatedContext("unverified_u", { email: "unv@example.com", email_verified: false }).firestore();
  await assertFails(unverifiedDb.collection("app_config").doc("billing").get());

  // Buyer submits OPay transfer proof
  const reqRef = userADb.collection("subscription_requests").doc("req_opay_1");
  await assertSucceeds(
    reqRef.set({
      userId: USER_A,
      userEmail: "buyer@example.com",
      senderName: "Tunde Balogun",
      planId: "monthly",
      amountNaira: 1500,
      paymentMethod: "opay_transfer",
      paymentRef: "OPAY_261211998877",
      status: "pending",
      createdAt: t0,
      updatedAt: t0,
    })
  );

  // Other user cannot read or tamper with buyer's request
  await assertFails(userBDb.collection("subscription_requests").doc("req_opay_1").get());
  await assertFails(userBDb.collection("subscription_requests").where("status", "==", "pending").get());
  await assertFails(
    userADb.collection("subscription_requests").doc("req_opay_1").update({
      status: "approved",
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Verified Admin lists pending requests, approves, and activates buyer's Pro entitlement
  await assertSucceeds(adminDb.collection("subscription_requests").get());
  await assertSucceeds(
    adminDb.collection("subscription_requests").doc("req_opay_1").update({
      status: "approved",
      updatedAt: new Date(Date.now() - 1000),
    })
  );
  await assertSucceeds(
    adminDb.collection("users").doc(USER_A).collection("entitlement").doc("current").set({
      planId: "monthly",
      amountNaira: 1500,
      expiresAtMs: Date.now() + 30 * 86400000,
      paymentMethod: "opay_transfer",
      paymentRef: "OPAY_261211998877",
      createdAt: t0,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Buyer has Pro quota bypass, STILL cannot list other users' requests or alter billing config
  await assertSucceeds(userADb.collection("users").doc(USER_A).collection("entitlement").doc("current").get());
  await assertFails(userADb.collection("subscription_requests").where("status", "==", "pending").get());
  await assertFails(userADb.collection("app_config").doc("billing").update({ maskedAccount: "******0000", updatedAt: new Date(Date.now() - 500) }));

  const quotaRef = userADb.collection("users").doc(USER_A).collection("ai_quota").doc(DATE_KEY);
  await assertSucceeds(
    quotaRef.set({
      dateKey: DATE_KEY,
      requestCount: 1,
      createdAt: t0,
      updatedAt: t0,
    })
  );
  await assertSucceeds(
    quotaRef.update({
      requestCount: 12,
      updatedAt: new Date(Date.now() - 1000),
    })
  );
});

test("Verified admin account has unlimited daily quota while unverified email spoof is rejected", async () => {
  const adminDb = testEnv.authenticatedContext(ADMIN_UID, { email: ADMIN_EMAIL, email_verified: true }).firestore();
  const adminQuotaRef = adminDb.collection("users").doc(ADMIN_UID).collection("ai_quota").doc(DATE_KEY);
  const t0 = new Date(Date.now() - 5000);

  await assertSucceeds(
    adminQuotaRef.set({
      dateKey: DATE_KEY,
      requestCount: 1,
      createdAt: t0,
      updatedAt: t0,
    })
  );
  await assertSucceeds(
    adminQuotaRef.update({
      requestCount: 25,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  const spoofUid = "spoof_user";
  const spoofDb = testEnv.authenticatedContext(spoofUid, { email: ADMIN_EMAIL, email_verified: false }).firestore();
  await assertFails(
    spoofDb.collection("users").doc(spoofUid).collection("ai_quota").doc(DATE_KEY).set({
      dateKey: DATE_KEY,
      requestCount: 4,
      createdAt: t0,
      updatedAt: t0,
    })
  );
});

test("Waitlist allows valid public signup creation while restricting reads/deletes strictly to verified admin", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  const userDb = testEnv.authenticatedContext(USER_A, { email: "user@example.com", email_verified: true }).firestore();
  const adminDb = testEnv.authenticatedContext(ADMIN_UID, { email: ADMIN_EMAIL, email_verified: true }).firestore();
  const now = new Date(Date.now() - 1000);

  await assertSucceeds(
    unauthDb.collection("waitlist").doc("wl_1700000000_ab12").set({
      fullName: "Engr. Tunde Balogun",
      contact: "+2348012345678",
      contactType: "whatsapp",
      role: "Site Engineer",
      source: "landing_page",
      createdAt: now,
    })
  );

  await assertFails(unauthDb.collection("waitlist").get());
  await assertFails(unauthDb.collection("waitlist").doc("wl_1700000000_ab12").get());
  await assertFails(userDb.collection("waitlist").get());
  await assertFails(userDb.collection("waitlist").doc("wl_1700000000_ab12").delete());

  await assertSucceeds(adminDb.collection("waitlist").get());
  await assertSucceeds(adminDb.collection("waitlist").doc("wl_1700000000_ab12").get());
});

test("Authenticated user can create, update, list, and delete own AI conversation sessions and nested messages; cross-user and tampered writes fail", async () => {
  const userADb = testEnv.authenticatedContext(USER_A, { email: "a@example.com", email_verified: true }).firestore();
  const userBDb = testEnv.authenticatedContext(USER_B, { email: "b@example.com", email_verified: true }).firestore();
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  const t0 = new Date(Date.now() - 5000);
  const t1 = new Date(Date.now() - 1000);

  const convRef = userADb.collection("users").doc(USER_A).collection("ai_conversations").doc("conv_1");
  const msgRef = convRef.collection("messages").doc("msg_1");

  await assertFails(unauthDb.collection("users").doc(USER_A).collection("ai_conversations").get());
  await assertFails(
    unauthDb
      .collection("users")
      .doc(USER_A)
      .collection("ai_conversations")
      .doc("conv_1")
      .collection("messages")
      .doc("msg_1")
      .get()
  );

  await assertSucceeds(
    convRef.set({
      title: "9-inch block estimate",
      previewText: "How many 9-inch blocks for 10m x 3m?",
      seqTimeMs: 1700000000000,
      createdAt: t0,
      updatedAt: t0,
    })
  );

  await assertSucceeds(
    msgRef.set({
      role: "user",
      text: "How many 9-inch blocks for 10m x 3m?",
      seqTimeMs: 1700000000000,
      createdAt: t0,
    })
  );

  await assertSucceeds(
    userADb.collection("users").doc(USER_A).collection("ai_conversations").orderBy("updatedAt", "desc").get()
  );
  await assertSucceeds(
    convRef.collection("messages").orderBy("createdAt", "asc").get()
  );

  await assertSucceeds(
    convRef.update({
      previewText: "You need about 300 hollow 9-inch blocks.",
      seqTimeMs: 1700000001000,
      updatedAt: t1,
    })
  );

  await assertFails(
    convRef.update({
      createdAt: t1,
      updatedAt: t1,
    })
  );

  await assertFails(
    userADb.collection("users").doc(USER_A).collection("ai_conversations").doc("conv_bad").set({
      id: "conv_bad",
      title: "Bad",
      previewText: "Bad",
      seqTimeMs: 1700000000002,
      createdAt: t0,
      updatedAt: t0,
    })
  );

  await assertFails(userBDb.collection("users").doc(USER_A).collection("ai_conversations").get());
  await assertFails(userBDb.collection("users").doc(USER_A).collection("ai_conversations").doc("conv_1").collection("messages").get());
  await assertFails(userBDb.collection("users").doc(USER_A).collection("ai_conversations").doc("conv_1").delete());

  await assertSucceeds(msgRef.delete());
  await assertSucceeds(convRef.delete());
});
