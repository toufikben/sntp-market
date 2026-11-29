/**
 * Single-use nonce + Play Integrity verification.
 *
 * Fail closed: a nonce is claimed atomically before anything else, and a token
 * is accepted only from Google's decode endpoint (or from the explicit,
 * non-production-only debug flag). A missing secret never means "allow".
 */

export const DEBUG_TOKEN = "fake-integrity-token";

export interface IntegrityConfig {
  /** Set only on staging/debug projects. Never set in the Play release project. */
  allowUnofficial?: boolean;
  serviceAccountJson?: string;
  packageName?: string;
  fetchImpl?: typeof fetch;
}

function config(): IntegrityConfig {
  return {
    allowUnofficial: Deno.env.get("ALLOW_UNOFFICIAL_INTEGRITY") === "true",
    serviceAccountJson: Deno.env.get("GOOGLE_SERVICE_ACCOUNT_JSON"),
    packageName: Deno.env.get("ANDROID_PACKAGE_NAME") ?? "dz.sntp.market",
  };
}

/** Returns false if this nonce was already used, i.e. the request is a replay. */
async function claimNonce(db: any, nonce: string, userId: string): Promise<boolean> {
  const { data, error } = await db.from("integrity_grants")
    .insert({ nonce, user_id: userId }, { onConflict: "nonce", ignoreDuplicates: true })
    .select("nonce");
  // Supabase returns an empty array when ignoreDuplicates skipped the insert.
  // That is exactly the replay signal; on a real error we also refuse.
  return !error && Array.isArray(data) && data.length > 0;
}

export async function verifyIntegrity(
  nonce: string,
  token: string,
  requestHash: string,
  userId: string,
  db: any,
  cfg: IntegrityConfig = config(),
): Promise<boolean> {
  if (!nonce || !token || !requestHash || !userId) return false;

  // Burn the nonce first. A bad token then costs the caller one attempt, but it
  // can never be replayed later with a different token that happens to pass.
  if (!await claimNonce(db, nonce, userId)) return false;

  if (cfg.allowUnofficial) {
    // Only the exact stub the debug client sends is accepted here. Any other
    // token still has to pass Google, so the flag is not a blanket bypass.
    return token === DEBUG_TOKEN;
  }

  if (!cfg.serviceAccountJson) return false;
  return verifyWithGoogle(token, requestHash, cfg);
}

async function verifyWithGoogle(
  token: string,
  requestHash: string,
  cfg: IntegrityConfig,
): Promise<boolean> {
  const fetchFn = cfg.fetchImpl ?? fetch;
  const access = await serviceAccessToken(cfg.serviceAccountJson!, fetchFn);
  if (!access) return false;

  const url =
    `https://playintegrity.googleapis.com/v1/${cfg.packageName}:decodeIntegrityToken`;
  const resp = await fetchFn(url, {
    method: "POST",
    headers: {
      Authorization: `Bearer ${access}`,
      "Content-Type": "application/json",
    },
    body: JSON.stringify({ integrityToken: token }),
  });
  if (!resp.ok) return false;

  const decoded = await resp.json();
  const payload = decoded?.tokenPayload;
  const verdict = payload?.appIntegrity?.appRecognitionVerdict;
  const devices: string[] = payload?.deviceIntegrity?.deviceRecognitionVerdict ?? [];
  // The hash is checked here, not recomputed in Edge: Google already hashed the
  // string we handed to standardIntegrityTokenRequest, and the decoded value is
  // the only trustworthy copy of what was actually signed.
  return verdict === "PLAY_RECOGNIZED" &&
    devices.includes("MEETS_DEVICE_INTEGRITY") &&
    payload?.requestDetails?.requestHash === requestHash;
}

const SCOPE = "https://www.googleapis.com/auth/playintegrity";
const TOKEN_URI = "https://oauth2.googleapis.com/token";

async function serviceAccessToken(serviceAccountJson: string, fetchFn: typeof fetch) {
  let sa: { client_email: string; private_key: string };
  try {
    sa = JSON.parse(serviceAccountJson);
  } catch {
    return null;
  }
  const now = Math.floor(Date.now() / 1000);
  const enc = (value: string) =>
    btoa(value).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
  const header = enc(JSON.stringify({ alg: "RS256", typ: "JWT" }));
  const claims = enc(JSON.stringify({
    iss: sa.client_email,
    scope: SCOPE,
    aud: TOKEN_URI,
    iat: now,
    exp: now + 3600,
  }));
  const input = `${header}.${claims}`;

  try {
    const pem = sa.private_key
      .replace(/-----BEGIN PRIVATE KEY-----/, "")
      .replace(/-----END PRIVATE KEY-----/, "")
      .replace(/\s+/g, "");
    const der = Uint8Array.from(atob(pem), (c) => c.charCodeAt(0));
    const key = await crypto.subtle.importKey(
      "pkcs8",
      der,
      { name: "RSASSA-PKCS1-v1_5", hash: "SHA-256" },
      false,
      ["sign"],
    );
    const sig = new Uint8Array(await crypto.subtle.sign(
      "RSASSA-PKCS1-v1_5",
      key,
      new TextEncoder().encode(input),
    ));
    const jwt = `${input}.${enc(String.fromCharCode(...sig))}`;
    const resp = await fetchFn(TOKEN_URI, {
      method: "POST",
      headers: { "Content-Type": "application/x-www-form-urlencoded" },
      body: new URLSearchParams({
        grant_type: "urn:ietf:params:oauth:grant-type:jwt-bearer",
        assertion: jwt,
      }),
    });
    if (!resp.ok) return null;
    const data = await resp.json();
    return typeof data.access_token === "string" ? data.access_token : null;
  } catch {
    return null;
  }
}
