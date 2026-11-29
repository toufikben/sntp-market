/** Service-account JWT -> Google access token, shared by Integrity and Billing. */
const TOKEN_URI = "https://oauth2.googleapis.com/token";

export async function googleAccessToken(
  serviceAccountJson: string | undefined,
  scope: string,
  fetchFn: typeof fetch = fetch,
): Promise<string | null> {
  if (!serviceAccountJson) return null;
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
    scope,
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
      "pkcs8", der,
      { name: "RSASSA-PKCS1-v1_5", hash: "SHA-256" },
      false, ["sign"],
    );
    const sig = new Uint8Array(await crypto.subtle.sign(
      "RSASSA-PKCS1-v1_5", key, new TextEncoder().encode(input),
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
