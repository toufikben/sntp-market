import { googleAccessToken } from "./google.ts";

/**
 * Single-use nonce + Play Integrity verification.
 * Fail closed: a missing secret never means "allow".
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
  // The debug-token bypass must be structurally impossible on the production
  // project, not one env flag away from it: honoured only when the flag is
  // set AND this project is not the store project. A stray env edit on prod
  // then fails closed (real verification) instead of opening the gate.
  const isProduction = (Deno.env.get("SUPABASE_URL") ?? "")
    .includes("achhfcaxesujgglcjqdk");
  return {
    allowUnofficial: Deno.env.get("ALLOW_UNOFFICIAL_INTEGRITY") === "true" && !isProduction,
    serviceAccountJson: Deno.env.get("GOOGLE_SERVICE_ACCOUNT_JSON"),
    packageName: Deno.env.get("ANDROID_PACKAGE_NAME") ?? "dz.sntp.market",
  };
}

/** Returns false if this nonce was already used, i.e. the request is a replay. */
async function claimNonce(db: any, nonce: string, userId: string): Promise<boolean> {
  const { data, error } = await db.from("integrity_grants")
    .insert({ nonce, user_id: userId }, { onConflict: "nonce", ignoreDuplicates: true })
    .select("nonce");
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
  if (!await claimNonce(db, nonce, userId)) return false;

  if (cfg.allowUnofficial) {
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
  const access = await googleAccessToken(
    cfg.serviceAccountJson,
    "https://www.googleapis.com/auth/playintegrity",
    fetchFn,
  );
  if (!access) return false;

  const url =
    `https://playintegrity.googleapis.com/v1/${cfg.packageName}:decodeIntegrityToken`;
  const resp = await fetchFn(url, {
    method: "POST",
    headers: { Authorization: `Bearer ${access}`, "Content-Type": "application/json" },
    body: JSON.stringify({ integrityToken: token }),
  });
  if (!resp.ok) return false;

  const decoded = await resp.json();
  const payload = decoded?.tokenPayload;
  const verdict = payload?.appIntegrity?.appRecognitionVerdict;
  const devices: string[] = payload?.deviceIntegrity?.deviceRecognitionVerdict ?? [];
  return verdict === "PLAY_RECOGNIZED" &&
    devices.includes("MEETS_DEVICE_INTEGRITY") &&
    payload?.requestDetails?.requestHash === requestHash;
}
