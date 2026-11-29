/** Minimal replay guard: a nonce is single-use, regardless of the token. */
export async function verifyIntegrity(
  nonce: string,
  token: string,
  requestHash: string,
  userId: string,
  db: any,
): Promise<boolean> {
  if (!nonce || !token || !requestHash || !userId) return false;
  const { data: grant } = await db.from("integrity_grants")
    .select("nonce, used_at").eq("nonce", nonce).single();
  if (!grant || (grant as any).used_at) return false;
  const { error } = await db.from("integrity_grants")
    .update({ used_at: new Date().toISOString() })
    .eq("nonce", nonce)
    .is("used_at", null);
  if (error) return false;
  return true;
}
