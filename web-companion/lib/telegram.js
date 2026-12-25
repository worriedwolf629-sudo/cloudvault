import fs from "node:fs";
import crypto from "node:crypto";
import { Readable } from "node:stream";
import { TelegramClient, Api } from "telegram";
import { StringSession } from "telegram/sessions/index.js";
import { CustomFile } from "telegram/client/uploads.js";
import { computeCheck } from "telegram/Password.js";
import { UNLIMITED_BYTES } from "./router.js";

export function parseFloodWaitSeconds(err) {
  const msg = String(err?.message || err || "");
  if (typeof err?.seconds === "number" && err.seconds > 0) return err.seconds;
  const m = msg.match(/FLOOD_WAIT[_\s](\d+)/i) || msg.match(/wait of (\d+) seconds/i);
  return m ? Number(m[1]) : null;
}

export function createTelegramManager(store) {
  const clients = new Map(); // accountId -> TelegramClient
  const pendingAuth = new Map(); // authToken -> { client, apiId, apiHash, phoneNumber, phoneCodeHash, createdAt }

  function cleanupPending() {
    const cutoff = Date.now() - 10 * 60_000;
    for (const [tok, p] of pendingAuth.entries()) {
      if (p.createdAt < cutoff) {
        p.client.disconnect().catch(() => {});
        pendingAuth.delete(tok);
      }
    }
  }

  async function startPhoneAuth({ phoneNumber, apiId, apiHash }) {
    cleanupPending();
    const numApiId = Number(apiId);
    if (!numApiId || !apiHash) throw new Error("Telegram API ID and API Hash are required (from my.telegram.org)");
    const cleanPhone = String(phoneNumber || "").trim();
    if (!cleanPhone) throw new Error("Phone number with country code is required (e.g. +919876543210)");

    const client = new TelegramClient(new StringSession(""), numApiId, String(apiHash).trim(), {
      connectionRetries: 5,
    });
    await client.connect();
    const sent = await client.sendCode({ apiId: numApiId, apiHash: String(apiHash).trim() }, cleanPhone);
    const authToken = crypto.randomBytes(16).toString("hex");
    pendingAuth.set(authToken, {
      client,
      apiId: numApiId,
      apiHash: String(apiHash).trim(),
      phoneNumber: cleanPhone,
      phoneCodeHash: sent.phoneCodeHash,
      createdAt: Date.now(),
    });
    // Persist API ID & encrypted API Hash for convenience
    store.updateSettings({ telegramApiId: numApiId, telegramApiHash: String(apiHash).trim() });
    return { authToken, isCodeViaApp: Boolean(sent.isCodeViaApp) };
  }

  async function completePhoneAuth({ authToken, code, password }) {
    const pending = pendingAuth.get(authToken);
    if (!pending) throw new Error("Telegram login session expired — please request a new code.");
    const { client, apiId, apiHash, phoneNumber, phoneCodeHash } = pending;

    try {
      if (password && pending.needsPassword) {
        const pwdInfo = await client.invoke(new Api.account.GetPassword());
        const srp = await computeCheck(pwdInfo, String(password));
        await client.invoke(new Api.auth.CheckPassword({ password: srp }));
      } else {
        try {
          await client.invoke(new Api.auth.SignIn({
            phoneNumber,
            phoneCodeHash,
            phoneCode: String(code || "").trim(),
          }));
        } catch (err) {
          const msg = String(err?.errorMessage || err?.message || "");
          if (msg.includes("SESSION_PASSWORD_NEEDED")) {
            pending.needsPassword = true;
            return { needsPassword: true };
          }
          throw err;
        }
      }

      const me = await client.getMe();
      const sessionString = client.session.save();
      const label = [me.firstName, me.lastName].filter(Boolean).join(" ") || me.username || phoneNumber;
      const account = store.upsertAccount({
        backendType: "TELEGRAM",
        displayName: `Telegram (${label})`,
        accountIdentifier: me.username ? `@${me.username}` : phoneNumber,
        authMode: "MTPROTO_GRAMJS",
        credentials: { sessionString, apiId, apiHash },
        isEnabled: true,
        isAuthenticated: true,
        status: "ACTIVE",
        usedBytes: 0,
        totalBytes: UNLIMITED_BYTES,
        capBytes: null,
      });

      clients.set(account.id, client);
      pendingAuth.delete(authToken);
      return { ok: true, account };
    } catch (err) {
      const wait = parseFloodWaitSeconds(err);
      if (wait) throw new Error(`Telegram rate limit: FLOOD_WAIT_${wait}s. Wait ${wait} seconds before retrying.`);
      throw new Error(err?.errorMessage || err?.message || "Telegram sign-in failed");
    }
  }

  async function getClient(accountId) {
    const existing = clients.get(accountId);
    if (existing?.connected) return existing;

    const acc = store.getAccount(accountId, true);
    if (!acc || acc.backendType !== "TELEGRAM" || !acc.credentials?.sessionString) {
      throw new Error("Telegram account not authenticated");
    }
    const globalCfg = store.getTelegramAppConfig();
    const apiId = Number(acc.credentials.apiId || globalCfg.apiId);
    const apiHash = acc.credentials.apiHash || globalCfg.apiHash;
    if (!apiId || !apiHash) throw new Error("Missing Telegram API ID or API Hash");

    const client = new TelegramClient(new StringSession(acc.credentials.sessionString), apiId, apiHash, {
      connectionRetries: 5,
    });
    await client.connect();
    clients.set(accountId, client);
    return client;
  }

  async function listChannels(accountId) {
    const client = await getClient(accountId);
    const dialogs = await client.getDialogs({ limit: 80 });
    return dialogs
      .filter((d) => d.isChannel)
      .map((d) => {
        const entity = d.entity;
        return {
          channelId: String(entity.id),
          accessHash: entity.accessHash ? String(entity.accessHash) : "",
          title: d.title || "Untitled Channel",
          isMegagroup: Boolean(entity.megagroup),
          isBroadcast: Boolean(entity.broadcast),
        };
      });
  }

  async function createPrivateVaultChannel(accountId, title = "CloudVault Private Vault") {
    const client = await getClient(accountId);
    const result = await client.invoke(new Api.channels.CreateChannel({
      title,
      about: "CloudVault private unlimited media vault (MTProto)",
      broadcast: true,
      megagroup: false,
    }));
    const ch = result.chats?.[0];
    if (!ch) throw new Error("Telegram did not return the created channel");
    const channelId = String(ch.id);
    const accessHash = ch.accessHash ? String(ch.accessHash) : "";
    store.updateAccountPatch(accountId, { channelId, channelAccessHash: accessHash });
    return { channelId, accessHash, title: ch.title || title };
  }

  function resolveChannelPeer(acc) {
    if (!acc.channelId) throw new Error("No Telegram vault channel selected yet — create or select one in Accounts.");
    return new Api.InputPeerChannel({
      channelId: BigInt(acc.channelId),
      accessHash: BigInt(acc.channelAccessHash || "0"),
    });
  }

  async function uploadFile({ accountId, filePath, fileName, mimeType, onProgress }) {
    const client = await getClient(accountId);
    const acc = store.getAccount(accountId, false);
    const peer = resolveChannelPeer(acc);
    const stat = fs.statSync(filePath);
    const customFile = new CustomFile(fileName, stat.size, filePath);

    try {
      const msg = await client.sendFile(peer, {
        file: customFile,
        forceDocument: true,
        caption: `CloudVault • ${fileName}`,
        workers: 4,
        progressCallback: (ratio) => {
          const done = Math.round(Number(ratio || 0) * stat.size);
          onProgress?.(done, stat.size);
        },
      });
      const docSize = Number(msg?.document?.size || msg?.media?.document?.size || stat.size);
      return {
        remoteId: `${acc.channelId}:${msg.id}`,
        remoteMetadata: JSON.stringify({ channelId: acc.channelId, messageId: msg.id, mimeType }),
        remoteSizeBytes: docSize,
      };
    } catch (err) {
      const wait = parseFloodWaitSeconds(err);
      if (wait) {
        store.updateAccountPatch(accountId, { status: "RATE_LIMITED", rateLimitedUntilMillis: Date.now() + wait * 1000 });
        throw new Error(`FLOOD_WAIT_${wait}`);
      }
      throw err;
    }
  }

  async function fetchMessageByRemoteId(accountId, remoteId) {
    const client = await getClient(accountId);
    const acc = store.getAccount(accountId, false);
    const parts = String(remoteId).split(":");
    const messageId = Number(parts.length > 1 ? parts[1] : parts[0]);
    const peer = resolveChannelPeer(acc);
    const messages = await client.getMessages(peer, { ids: [messageId] });
    const msg = messages?.[0];
    if (!msg || !msg.media) throw new Error(`Telegram message #${messageId} not found`);
    return { client, msg };
  }

  async function downloadToFile({ accountId, remoteId, destPath }) {
    const { client, msg } = await fetchMessageByRemoteId(accountId, remoteId);
    const buffer = await client.downloadMedia(msg, {});
    fs.writeFileSync(destPath, buffer);
    return destPath;
  }

  async function getRangeStream({ accountId, remoteId, start, end }) {
    const { client, msg } = await fetchMessageByRemoteId(accountId, remoteId);
    const totalSize = Number(msg.media?.document?.size || 0);
    const rangeStart = Math.max(0, start || 0);
    const rangeEnd = end != null ? Math.min(end, totalSize - 1) : totalSize - 1;
    const bytesWanted = rangeEnd - rangeStart + 1;

    // MTProto iterDownload requires offsets aligned to 4096 bytes
    const align = 4096;
    const alignedOffset = Math.floor(rangeStart / align) * align;
    const skipFirst = rangeStart - alignedOffset;

    const iter = client.iterDownload({
      file: msg.media,
      offset: BigInt(alignedOffset),
      requestSize: 512 * 1024,
      limit: Math.ceil((bytesWanted + skipFirst) / (512 * 1024)) + 1,
    });

    async function* sliced() {
      let skipped = 0;
      let emitted = 0;
      for await (const chunk of iter) {
        let buf = Buffer.from(chunk);
        if (skipped < skipFirst) {
          const need = skipFirst - skipped;
          if (buf.length <= need) { skipped += buf.length; continue; }
          buf = buf.subarray(need);
          skipped = skipFirst;
        }
        const rem = bytesWanted - emitted;
        if (rem <= 0) break;
        if (buf.length > rem) buf = buf.subarray(0, rem);
        emitted += buf.length;
        yield buf;
        if (emitted >= bytesWanted) break;
      }
    }

    return {
      totalSize,
      rangeStart,
      rangeEnd,
      contentLength: bytesWanted,
      nodeStream: Readable.from(sliced()),
    };
  }

  async function deleteMessage({ accountId, remoteId }) {
    const client = await getClient(accountId);
    const acc = store.getAccount(accountId, false);
    const parts = String(remoteId).split(":");
    const messageId = Number(parts.length > 1 ? parts[1] : parts[0]);
    const peer = resolveChannelPeer(acc);
    await client.deleteMessages(peer, [messageId], { revoke: true });
  }

  async function disconnect(accountId) {
    const c = clients.get(accountId);
    if (c) {
      await c.disconnect().catch(() => {});
      clients.delete(accountId);
    }
  }

  return {
    startPhoneAuth, completePhoneAuth, getClient,
    listChannels, createPrivateVaultChannel,
    uploadFile, downloadToFile, getRangeStream, deleteMessage, disconnect,
  };
}
