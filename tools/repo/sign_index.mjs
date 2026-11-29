#!/usr/bin/env node
/**
 * Signs repo/index.json with tools/repo/private.pem → repo/index.json.sig
 * (base64 DER ECDSA over SHA-256 — the exact encoding the app verifies with
 * JCA `SHA256withECDSA`, spec §7.4).
 *
 * Deterministic on the same input + key, so CI can re-verify.
 */
import { createSign } from "node:crypto";
import { createPrivateKey } from "node:crypto";
import { existsSync, readFileSync, writeFileSync } from "node:fs";

const INDEX = "repo/index.json";
const SIG = "repo/index.json.sig";
const KEY = "tools/repo/private.pem";

if (!existsSync(INDEX)) {
  console.error("Missing repo/index.json — run build_index.mjs first.");
  process.exit(1);
}
if (!existsSync(KEY)) {
  console.error(`Missing ${KEY} — run gen_keys.mjs on the maintainer machine.`);
  process.exit(1);
}

const key = createPrivateKey(readFileSync(KEY));
const data = readFileSync(INDEX);
const signature = createSign("sha256").update(data).sign(key);
writeFileSync(SIG, signature.toString("base64") + "\n");
console.log(`Wrote ${SIG} (${signature.length} bytes DER).`);
console.log("Publish repo/index.json, repo/index.json.sig and repo/plugins/ together.");
