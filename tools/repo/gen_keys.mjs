#!/usr/bin/env node
/**
 * Generates the ECDSA P-256 key pair for the official plugin repo
 * (spec §7.4). Run once; the private half signs index.json, the public half
 * is embedded in the app (app/.../core/repo/OfficialRepo.kt) and kept here
 * as reference.
 *
 * private.pem is gitignored — it must never leave the maintainer's machine.
 */
import { generateKeyPairSync } from "node:crypto";
import { writeFileSync } from "node:fs";

const { privateKey, publicKey } = generateKeyPairSync("ec", { namedCurve: "prime256v1" });

writeFileSync(
  "tools/repo/private.pem",
  privateKey.export({ type: "sec1", format: "pem" }),
  { mode: 0o600 },
);
writeFileSync("tools/repo/public.pem", publicKey.export({ type: "spki", format: "pem" }));

console.log("Wrote tools/repo/private.pem (gitignored) and tools/repo/public.pem.");
console.log("Copy the PEM body of public.pem into OfficialRepo.PUBLIC_KEY_PEM if it changed.");
