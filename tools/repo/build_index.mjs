#!/usr/bin/env node
/**
 * Builds repo/index.json from the plugin ZIPs in repo/plugins/ (spec §7.4).
 * Each ZIP's manifest.json supplies {id, name, version, type}; the file
 * supplies url (INDEX_URL base), sha256 and size. Output is deterministic
 * (sorted by id, stable 2-space JSON) so signatures are reproducible.
 *
 * Usage: node tools/repo/build_index.mjs [repoBase]
 *   repoBase defaults to the official GitHub Pages URL in OfficialRepo.kt.
 *
 * Requires the `unzip` binary on PATH (used only to read manifest.json).
 */
import { execFileSync } from "node:child_process";
import { createHash } from "node:crypto";
import { existsSync, mkdirSync, readdirSync, readFileSync, writeFileSync } from "node:fs";
import { join } from "node:path";

const OFFICIAL_BASE = "https://lenoxlkz.github.io/komorebi/repo";
const base = (process.argv[2] ?? OFFICIAL_BASE).replace(/\/+$/, "");

const pluginsDir = "repo/plugins";
if (!existsSync(pluginsDir)) {
  console.error(`Missing ${pluginsDir}/ — put signed plugin ZIPs there first.`);
  process.exit(1);
}

const entries = [];
for (const file of readdirSync(pluginsDir).sort()) {
  if (!file.endsWith(".zip")) continue;
  const path = join(pluginsDir, file);
  let manifest;
  try {
    manifest = JSON.parse(execFileSync("unzip", ["-p", path, "manifest.json"]).toString("utf8"));
  } catch (err) {
    console.error(`${file}: unreadable manifest.json (${err.message})`);
    process.exit(1);
  }
  for (const field of ["id", "name", "version", "type"]) {
    if (manifest[field] === undefined) {
      console.error(`${file}: manifest is missing '${field}'`);
      process.exit(1);
    }
  }
  if (typeof manifest.version !== "number" || manifest.version <= 0) {
    console.error(`${file}: version must be a positive integer`);
    process.exit(1);
  }
  entries.push({
    id: manifest.id,
    name: manifest.name,
    version: manifest.version,
    type: manifest.type,
    url: `${base}/plugins/${encodeURIComponent(file)}`,
    sha256: createHash("sha256").update(readFileSync(path)).digest("hex"),
    size: Number(execFileSync("stat", ["-c", "%s", path]).toString().trim()),
  });
}

if (entries.length === 0) {
  console.error(`No .zip files under ${pluginsDir}/ — nothing to index.`);
  process.exit(1);
}

mkdirSync("repo", { recursive: true });
writeFileSync("repo/index.json", JSON.stringify({ plugins: entries }, null, 2) + "\n");
console.log(`Wrote repo/index.json with ${entries.length} plugin(s).`);
console.log("Now sign it: node tools/repo/sign_index.mjs");
