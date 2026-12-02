import { cleanPageUrl, cleanSenderName, handlePushDispatch, parseDispatchRequest, parseServiceAccount } from "./handler.ts";

function assertEquals(actual: unknown, expected: unknown) {
  if (actual !== expected) throw new Error(`Expected ${String(expected)}, got ${String(actual)}`);
}

function assertThrows(fn: () => unknown) {
  let threw = false;
  try { fn(); } catch { threw = true; }
  if (!threw) throw new Error("Expected function to throw");
}

Deno.test("sender names are privacy-safe and bounded", () => {
  assertEquals(cleanSenderName("  vjplus  "), "vjplus");
  assertEquals(cleanSenderName("\n\t"), "Someone on ZEROCHILL");
  assertEquals(cleanSenderName("x".repeat(100)).length, 64);
});

Deno.test("push requests accept only strict supported event shapes", () => {
  const dm = parseDispatchRequest({ message_id: "550e8400-e29b-41d4-a716-446655440000" });
  assertEquals(dm.kind, "direct_message");
  const reply = parseDispatchRequest({
    event_type: "comment_reply",
    reply_id: "6ba7b810-9dad-41d1-80b4-00c04fd430c8",
  });
  assertEquals(reply.kind, "comment_reply");
  const like = parseDispatchRequest({
    event_type: "comment_like",
    comment_id: "7d444840-9dc0-4c2d-bccf-1de3b50ac4d5",
    user_id: "8f14e45f-ea5a-4f1d-a2b3-c4d5e6f78901",
  });
  assertEquals(like.kind, "comment_like");
  const follow = parseDispatchRequest({
    event_type: "new_follower",
    follow_id: "6ba7b810-9dad-41d1-80b4-00c04fd430c8",
  });
  assertEquals(follow.kind, "new_follower");
  for (const eventType of ["follow_request", "follow_approved"]) {
    assertEquals(parseDispatchRequest({
      event_type: eventType,
      follow_id: "6ba7b810-9dad-41d1-80b4-00c04fd430c8",
    }).kind, eventType);
    assertThrows(() => parseDispatchRequest({
      event_type: eventType,
      follow_id: "6ba7b810-9dad-41d1-80b4-00c04fd430c8",
      actor_id: "550e8400-e29b-41d4-a716-446655440000",
    }));
  }
  assertThrows(() => parseDispatchRequest({
    event_type: "new_follower",
    follow_id: "6ba7b810-9dad-41d1-80b4-00c04fd430c8",
    recipient_id: "550e8400-e29b-41d4-a716-446655440000",
  }));
  assertThrows(() => parseDispatchRequest({
    event_type: "comment_reply",
    reply_id: "6ba7b810-9dad-41d1-80b4-00c04fd430c8",
    body: "must not be accepted",
  }));
  assertThrows(() => parseDispatchRequest({ event_type: "comment_like" }));
});

Deno.test("social content URLs are bounded and strip fragments", () => {
  assertEquals(cleanPageUrl("https://example.test/video/1#comments"), "https://example.test/video/1");
  assertEquals(cleanPageUrl("javascript:alert(1)"), "");
  assertEquals(cleanPageUrl("not a url"), "");
});

Deno.test("service account configuration is validated without exposing secrets", () => {
  const parsed = parseServiceAccount(JSON.stringify({
    project_id: "zerochill-test",
    client_email: "push@example.test",
    private_key: "-----BEGIN PRIVATE KEY-----\nZmFrZQ==\n-----END PRIVATE KEY-----",
    token_uri: "https://oauth2.googleapis.com/token",
  }));
  assertEquals(parsed.project_id, "zerochill-test");
  assertEquals(parsed.client_email, "push@example.test");
  assertThrows(() => parseServiceAccount("{}"));
});

Deno.test("request and approval fanout honors preferences, stale events, and atomic claims", async () => {
  const originalFetch = globalThis.fetch;
  const previousUrl = Deno.env.get("SUPABASE_URL");
  const previousKey = Deno.env.get("SUPABASE_SERVICE_ROLE_KEY");
  const actor = "550e8400-e29b-41d4-a716-446655440000";
  const recipient = "7d444840-9dc0-4c2d-bccf-1de3b50ac4d5";
  const event = "6ba7b810-9dad-41d1-80b4-00c04fd430c8";
  const fixtureKeys = await crypto.subtle.generateKey({
    name: "RSASSA-PKCS1-v1_5",
    modulusLength: 2048,
    publicExponent: new Uint8Array([1, 0, 1]),
    hash: "SHA-256",
  }, true, ["sign", "verify"]);
  const keyBytes = new Uint8Array(await crypto.subtle.exportKey("pkcs8", fixtureKeys.privateKey));
  const key = btoa(String.fromCharCode(...keyBytes));
  const sent: Array<{ data: Record<string, string>; android: { ttl: string } }> = [];
  const claimed = new Set<string>();
  let disabled = false;
  let active = true;
  let cancelBeforeClaim = false;
  let claimCount = 0;

  function dispatch(kind: string, webhookKey = "fixture-webhook") {
    return handlePushDispatch(new Request("https://fixture.invalid/functions/v1/push-dispatch", {
      method: "POST",
      headers: { "x-zerochill-push-key": webhookKey },
      body: JSON.stringify({ event_type: kind, follow_id: event }),
    }));
  }

  try {
    Deno.env.set("SUPABASE_URL", "https://fixture.invalid");
    Deno.env.set("SUPABASE_SERVICE_ROLE_KEY", "fixture-service-key");
    globalThis.fetch = (input, init) => {
      const url = new URL(input instanceof Request ? input.url : String(input));
      const body = typeof init?.body === "string" && init.body.startsWith("{")
        ? JSON.parse(init.body)
        : {};
      const reply = (value: unknown) => Promise.resolve(Response.json(value));
      switch (url.pathname) {
        case "/rest/v1/rpc/verify_zerochill_push_webhook":
          return reply(body.p_secret === "fixture-webhook");
        case "/rest/v1/rpc/zerochill_relationship_push_event": {
          if (!active || claimed.has(body.kind)) return reply(null);
          if (body.claim) {
            claimCount++;
            if (cancelBeforeClaim) return reply(null);
            claimed.add(body.kind);
          }
          return reply({ actor_id: actor, recipient_id: recipient });
        }
        case "/rest/v1/notification_preferences": {
          assertEquals(url.searchParams.get("select"), "new_followers");
          assertEquals(url.searchParams.get("user_id"), "eq." + recipient);
          return reply([{ new_followers: !disabled }]);
        }
        case "/rest/v1/push_device_tokens":
          return reply([{ user_id: recipient, firebase_installation_id: "fixture-Firebase-installation" }]);
        case "/rest/v1/rpc/get_zerochill_firebase_service_account":
          return reply(JSON.stringify({
            project_id: "zerochill-fixture",
            client_email: "fixture@example.invalid",
            private_key: "-----BEGIN PRIVATE KEY-----\n" + key + "\n-----END PRIVATE KEY-----",
            token_uri: "https://fixture.invalid/token",
          }));
        case "/token":
          return reply({ access_token: "fixture-access-token" });
        case "/v1/projects/zerochill-fixture/messages:send":
          assertEquals(url.hostname, "fcm.googleapis.com");
          sent.push(body.message);
          return reply({ name: "fixture-message" });
        default:
          throw new Error(`Unexpected test request: ${url.pathname}`);
      }
    };

    assertEquals((await dispatch("follow_request", "bad-key")).status, 401);
    disabled = true;
    assertEquals((await (await dispatch("follow_request")).json()).skipped, "disabled");
    assertEquals(claimCount, 0);
    disabled = false;
    active = false;
    assertEquals((await (await dispatch("follow_request")).json()).skipped, "follow_unavailable");
    active = true;
    cancelBeforeClaim = true;
    assertEquals((await (await dispatch("follow_request")).json()).skipped, "follow_unavailable");
    assertEquals(sent.length, 0);
    cancelBeforeClaim = false;

    assertEquals((await (await dispatch("follow_request")).json()).sent, 1);
    assertEquals((await (await dispatch("follow_request")).json()).skipped, "follow_unavailable");
    assertEquals((await (await dispatch("follow_approved")).json()).sent, 1);
    assertEquals(sent.length, 2);
    assertEquals(sent[0].android.ttl, "3600s");
    assertEquals(sent[0].data.event_id, "follow_request:" + event);
    assertEquals(sent[1].data.event_id, "follow_approved:" + event);
    for (const message of sent) {
      assertEquals(Object.keys(message.data).sort().join(","), "event_id,recipient_id,type");
      assertEquals(message.data.recipient_id, recipient);
    }
  } finally {
    globalThis.fetch = originalFetch;
    if (previousUrl === undefined) Deno.env.delete("SUPABASE_URL");
    else Deno.env.set("SUPABASE_URL", previousUrl);
    if (previousKey === undefined) Deno.env.delete("SUPABASE_SERVICE_ROLE_KEY");
    else Deno.env.set("SUPABASE_SERVICE_ROLE_KEY", previousKey);
  }
});
