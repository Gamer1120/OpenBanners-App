#!/usr/bin/env node
// Banner Together interop harness: runs the WEBSITE's own JavaScript (unchanged
// copies of src/bannerTogether*.js, only the i18n import is stubbed) so the app's
// Kotlin port can be checked byte for byte against it.
//
//   node interop.mjs vectors            JSON vectors made by the website code (JS -> Kotlin)
//   node interop.mjs verify < in.json   checks values made by the app (Kotlin -> JS)
//   node interop.mjs serve              runs server/banner-together-signal.mjs on a free
//                                       localhost port, prints {"port":N}, stops on stdin EOF
//
// Website checkout: $OB_WEBSITE_SRC, else /mnt/ssd/michael/tmp/ob-app-ref, else ~/openbanners-src.
import { createHash } from "node:crypto";
import { existsSync, mkdirSync, readFileSync, writeFileSync } from "node:fs";
import { homedir, tmpdir } from "node:os";
import { join } from "node:path";
import { pathToFileURL } from "node:url";

const candidates = [
  process.env.OB_WEBSITE_SRC,
  "/mnt/ssd/michael/tmp/ob-app-ref",
  join(homedir(), "openbanners-src"),
].filter(Boolean);
const websiteDir = candidates.find((dir) => existsSync(join(dir, "src", "bannerTogetherLiveCrypto.js")));
if (!websiteDir) {
  process.stderr.write("Website source not found\n");
  process.exit(3);
}

const MODULES = [
  "bannerTogether",
  "bannerTogetherLiveCrypto",
  "bannerTogetherLiveApi",
  "bannerTogetherPeerMesh",
  "bannerTogetherGroupComparison",
];

function loadWebsiteModules() {
  const sources = MODULES.map((name) => readFileSync(join(websiteDir, "src", name + ".js"), "utf8"));
  const hash = createHash("sha256").update(sources.join("\u0000")).digest("hex").slice(0, 16);
  const dir = join(tmpdir(), "ob-together-interop-" + hash);
  mkdirSync(dir, { recursive: true });
  MODULES.forEach((name, index) => {
    // Only the relative import specifiers change (Vite resolves "./x", Node needs "./x.js").
    const source = sources[index].replace(/from "\.\/([A-Za-z0-9]+)"/g, 'from "./$1.js"');
    writeFileSync(join(dir, name + ".js"), source);
  });
  writeFileSync(
    join(dir, "i18n.js"),
    [
      "const fill = (text, vars = {}) => String(text).replace(/\\{(\\w+)\\}/g, (m, k) => (k in vars ? String(vars[k]) : m));",
      "export const t = (text, vars) => fill(text, vars);",
      "export const tk = (text) => text;",
      "export const tn = (one, other, count, vars = {}) => fill(count === 1 ? one : other, { count, ...vars });",
      "export const getLanguage = () => 'en';",
      "",
    ].join("\n")
  );
  return Promise.all(MODULES.map((name) => import(pathToFileURL(join(dir, name + ".js")).href))).then(
    (loaded) => Object.fromEntries(MODULES.map((name, index) => [name, loaded[index]]))
  );
}

async function readStdin() {
  const chunks = [];
  for await (const chunk of process.stdin) chunks.push(chunk);
  return Buffer.concat(chunks).toString("utf8");
}

const NOW = Date.parse("2026-12-09T12:00:00.000Z");
const CREATED_AT = "2026-12-09T11:30:00.000Z";

async function vectors(m) {
  const invite = m.bannerTogether;
  const crypto = m.bannerTogetherLiveCrypto;
  const mesh = m.bannerTogetherPeerMesh;
  const placeId = "netherlands-amsterdam ünïcødé/?#";
  const rawIds = ["banner-1", "zeta \"quoted\" \\ back", "日本語-バナー", "emoji-😀"];
  const rawHash = await invite.createBannerTogetherInviteHash({ placeId, bannerIds: rawIds, createdAt: CREATED_AT });
  const manyIds = Array.from({ length: 1000 }, (_v, i) => "place-banner-number-" + String(i).padStart(4, "0") + "-abcdef");
  const gzipHash = await invite.createBannerTogetherInviteHash({ placeId: "big-place", bannerIds: manyIds, createdAt: CREATED_AT });
  const inviteUrl = await invite.createBannerTogetherInviteUrl({
    origin: "https://openbanners.org",
    placeId,
    bannerIds: rawIds,
    createdAt: CREATED_AT,
  });

  const roomSecret = "AAECAwQFBgcICQoLDA0ODxAREhMUFRYXGBkaGxwdHh8";
  const roomId = "ICEiIyQlJicoKSorLC0uLw";
  const participantId = "MDEyMzQ1Njc4OTo7PD0-Pw";
  const roomVerifier = await crypto.hashBannerTogetherLiveRoomSecret(roomSecret);
  const lists = {
    todo: ["b-2", "a-1", "ü-3"],
    done: ["d-1"],
    blacklist: ["h-1", "h-0"],
  };
  const envelope = await crypto.encryptBannerTogetherLiveSnapshot({
    roomSecret,
    roomId,
    placeId,
    participantId,
    sequence: 1765281600,
    capturedAt: CREATED_AT,
    agentName: "Agënt Name",
    shareWhileOffline: true,
    lists,
    now: NOW,
  });
  const envelopeNoAgent = await crypto.encryptBannerTogetherLiveSnapshot({
    roomSecret,
    roomId,
    placeId,
    participantId,
    sequence: 7,
    capturedAt: CREATED_AT,
    lists: { todo: [], done: [], blacklist: [] },
    now: NOW,
  });
  const liveInviteUrl = crypto.createBannerTogetherLiveInviteUrl({
    origin: "https://openbanners.org",
    placeId,
    roomId,
    roomSecret,
  });
  const message = { version: 1, type: "snapshot", participantId, sequence: 1765281600, envelope };
  const frames = mesh.chunkBannerTogetherLiveMessage(message, { messageId: "AAAAAAAAAAAAAAAA" });
  const bigLists = {
    todo: Array.from({ length: 900 }, (_v, i) => "todo-banner-" + String(i).padStart(5, "0") + "-with-a-longer-identifier"),
    done: [],
    blacklist: [],
  };
  const bigEnvelope = await crypto.encryptBannerTogetherLiveSnapshot({
    roomSecret, roomId, placeId, participantId, sequence: 9, capturedAt: CREATED_AT, lists: bigLists, now: NOW,
  });
  const bigFrames = mesh.chunkBannerTogetherLiveMessage(
    { version: 1, type: "snapshot", participantId, sequence: 9, envelope: bigEnvelope },
    { messageId: "_____________-__" }
  );
  const clearedFrames = mesh.chunkBannerTogetherLiveMessage(
    { version: 1, type: "snapshot-cleared", participantId, sequence: 10 },
    { messageId: "AQIDBAUGBwgJCgsM" }
  );

  const comparison = m.bannerTogetherGroupComparison;
  const participants = [
    { id: "me", label: "You" },
    { id: "p2", label: "Alice" },
    { id: "p3", label: "Bob" },
  ];
  const presets = Object.values(comparison.BANNER_TOGETHER_GROUP_PRESET_IDS).map((presetId) => ({
    presetId,
    clauses: comparison.getBannerTogetherGroupPresetClauses(presetId, participants, "me"),
  }));

  return {
    now: NOW,
    createdAt: CREATED_AT,
    placeId,
    rawIds,
    rawHash,
    gzipHash,
    inviteUrl,
    roomSecret,
    roomId,
    participantId,
    roomVerifier,
    lists,
    envelope,
    envelopeNoAgent,
    liveInviteUrl,
    liveInviteHash: crypto.createBannerTogetherLiveInviteHash({ roomSecret }),
    frames,
    bigFrames,
    clearedFrames,
    presets,
  };
}

async function verify(m, input) {
  const out = {};
  const invite = m.bannerTogether;
  const crypto = m.bannerTogetherLiveCrypto;
  const mesh = m.bannerTogetherPeerMesh;
  const tryRun = async (fn) => {
    try {
      return { ok: true, value: await fn() };
    } catch (error) {
      return { ok: false, error: String(error?.message ?? error) };
    }
  };
  if (input.inviteHashes) {
    out.invites = await Promise.all(
      input.inviteHashes.map((hash) => tryRun(() => invite.parseBannerTogetherInviteHash(hash, { now: input.now })))
    );
  }
  if (input.inviteRequests) {
    // The same inputs encoded by the website, for a byte-for-byte comparison.
    out.inviteHashesFromJs = await Promise.all(
      input.inviteRequests.map((request) => tryRun(() => invite.createBannerTogetherInviteHash(request)))
    );
    out.inviteUrlsFromJs = await Promise.all(
      input.inviteRequests.map((request) =>
        tryRun(() => invite.createBannerTogetherInviteUrl({ origin: "https://openbanners.org", ...request }))
      )
    );
  }
  if (input.verifiers) {
    out.verifiers = await Promise.all(input.verifiers.map((secret) => tryRun(() => crypto.hashBannerTogetherLiveRoomSecret(secret))));
  }
  if (input.snapshots) {
    out.snapshots = await Promise.all(
      input.snapshots.map((snapshot) => tryRun(() => crypto.decryptBannerTogetherLiveSnapshot({ ...snapshot, now: input.now })))
    );
  }
  if (input.liveInvites) {
    out.liveInviteUrls = input.liveInvites.map((request) =>
      crypto.createBannerTogetherLiveInviteUrl({ origin: "https://openbanners.org", ...request })
    );
    out.liveInviteParses = input.liveInvites.map((request) => {
      try {
        return { ok: true, value: crypto.parseBannerTogetherLiveInviteHash(request.hash, request) };
      } catch (error) {
        return { ok: false, error: String(error.message) };
      }
    });
  }
  if (input.frameSets) {
    out.messages = input.frameSets.map(({ participantId, frames }) => {
      const reassembler = new mesh.BannerTogetherLiveMessageReassembler();
      try {
        let message = null;
        frames.forEach((frame) => {
          message = reassembler.push(frame, { participantId, now: input.now }) ?? message;
        });
        return { ok: true, value: message };
      } catch (error) {
        return { ok: false, error: String(error.message) };
      }
    });
  }
  if (input.chunkRequests) {
    out.chunks = input.chunkRequests.map(({ message, messageId }) => mesh.chunkBannerTogetherLiveMessage(message, { messageId }));
  }
  if (input.evaluations) {
    out.evaluations = input.evaluations.map((request) => {
      try {
        const result = m.bannerTogetherGroupComparison.evaluateBannerTogetherGroupComparison(request);
        return {
          ok: true,
          value: {
            ids: result.results.map((r) => r.id),
            statuses: result.results.map((r) => r.participantStatuses),
            missingCatalogCount: result.missingCatalogCount,
            missingMatchingCatalogCount: result.missingMatchingCatalogCount,
          },
        };
      } catch (error) {
        return { ok: false, error: String(error.message) };
      }
    });
  }
  return out;
}

async function serve() {
  const { createSignalingServer } = await import(
    pathToFileURL(join(websiteDir, "server", "banner-together-signal.mjs")).href
  );
  const signaling = createSignalingServer({ longPollMs: Number(process.env.OB_LONG_POLL_MS || 2000) });
  const address = await signaling.listen(Number(process.env.OB_SIGNAL_PORT || 0), process.env.OB_SIGNAL_HOST || "127.0.0.1");
  process.stdout.write(JSON.stringify({ port: address.port }) + "\n");
  const stop = async () => {
    await signaling.close().catch(() => {});
    process.exit(0);
  };
  process.stdin.on("end", stop);
  process.stdin.resume();
  process.once("SIGTERM", stop);
  process.once("SIGINT", stop);
}

const command = process.argv[2];
if (command === "serve") {
  await serve();
} else {
  const modules = await loadWebsiteModules();
  if (command === "vectors") {
    process.stdout.write(JSON.stringify(await vectors(modules), null, 1) + "\n");
  } else if (command === "verify") {
    process.stdout.write(JSON.stringify(await verify(modules, JSON.parse(await readStdin()))) + "\n");
  } else {
    process.stderr.write("usage: interop.mjs vectors|verify|serve\n");
    process.exit(2);
  }
}
