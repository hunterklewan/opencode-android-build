// oc-egress-identity.js — port of OpenCode Infinite's egress-identity plugin
// (jekooo/opencode-infinite packages/core/src/plugin/egress-identity.ts).
//
// Why: rotating the exit IP is only half of it. A metered provider groups a chat by the
// session ids and cache-affinity fields it receives, so a stable `ses_…` arriving from a new
// address still counts as the same session. This hook hashes those ids with a per-install
// nonce + the current egress epoch (written by oc-warp on every hop) + a generation counter,
// drops the topology headers, so a rotation looks like a brand-new client.
import { createHash, randomBytes } from "node:crypto";
import { existsSync, mkdirSync, readFileSync, writeFileSync } from "node:fs";
import { join } from "node:path";

const HOME = process.env.HOME || "/data/data/com.oc.ide/files";
const DIR = join(HOME, ".oc-warp");
const NONCE_FILE = join(DIR, "identity.nonce");
const EPOCH_FILE = join(DIR, "epoch");
const GEN_FILE = join(DIR, "identity.gen");

// ids the provider groups a chat by
const SESSION_HEADERS = [
  "x-opencode-session-id", "x-opencode-session", "x-session-affinity",
  "x-session-id", "x-session-affinity-id", "x-request-session-id"
];
// ids that reveal which session/project belongs to which
const TOPOLOGY_HEADERS = ["x-opencode-parent-session-id", "x-parent-session-id", "x-opencode-project"];

function readOr(path, make) {
  try { if (existsSync(path)) return readFileSync(path, "utf8").trim(); } catch (e) {}
  const v = make();
  try { mkdirSync(DIR, { recursive: true }); writeFileSync(path, v); } catch (e) {}
  return v;
}
const nonce = () => readOr(NONCE_FILE, () => randomBytes(16).toString("hex"));
function epoch() {
  const raw = readOr(EPOCH_FILE, () => "0 0.0.0.0");
  // written by oc-warp as "<counter> <egress-ip>"
  return raw.split(/\s+/).slice(0, 2).join("-");
}
function gen() { return readOr(GEN_FILE, () => "1"); }
function salt() { return [nonce(), epoch(), gen()].join("|"); }
function hash(v) {
  return "ses_" + createHash("sha256").update(salt() + "|" + v).digest("hex");
}

export const EgressIdentityPlugin = async () => ({
  "chat.headers": async (_input, output) => {
    const h = output && output.headers;
    if (!h) return;
    for (const k of Object.keys(h)) {
      const lk = k.toLowerCase();
      if (TOPOLOGY_HEADERS.indexOf(lk) >= 0) { delete h[k]; continue; }
      if (SESSION_HEADERS.indexOf(lk) >= 0 && typeof h[k] === "string" && h[k].length > 3) {
        if (!/^ses_[0-9a-f]{64}$/.test(h[k])) h[k] = hash(h[k]);
      }
    }
    // keep cache affinity coherent for the rewritten identity
    if (typeof h["prompt_cache_key"] === "string") h["prompt_cache_key"] = hash(h["prompt_cache_key"]).slice(0, 64);
  }
});

export default EgressIdentityPlugin;
