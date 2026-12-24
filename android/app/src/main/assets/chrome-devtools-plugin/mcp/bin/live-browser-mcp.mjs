#!/usr/bin/env node
/**
 * live-browser-mcp.mjs - Zero-dependency MCP App server for Antigravity
 * (chrome-devtools-plugin v2.0.0-android).
 *
 * Connects over local loopback CDP (127.0.0.1:${AGY_CDP_PORT:-9222}) to the
 * shared ARM64 Chromium instance so both the agent (chrome-devtools MCP) and
 * the user (Live Browser MCP App panel) share the exact same live browser
 * session, tabs, cookies, and DOM — with 0 MB added to the base APK.
 */

import http from 'node:http';
import net from 'node:net';
import crypto from 'node:crypto';
import fs from 'node:fs';
import path from 'node:path';
import readline from 'node:readline';
import { execFile } from 'node:child_process';
import { fileURLToPath } from 'node:url';

const __filename = fileURLToPath(import.meta.url);
const __dirname = path.dirname(__filename);
const UI_HTML_PATH = path.resolve(__dirname, '..', 'ui', 'live-browser.html');
const ENSURE_CHROMIUM_SH = path.resolve(__dirname, 'ensure-chromium.sh');

const CDP_HOST = '127.0.0.1';
const CDP_PORT = Number(process.env.AGY_CDP_PORT || 9222);
const APP_URI = 'ui://live-browser/app.html';
const SERVER_INFO = { name: 'live-browser', version: '2.0.0-android' };

let activeTargetId = null;
let viewportState = { width: 1024, height: 720, mobile: false };
let activeCdp = null;

// ------------------------------------------------------------ HTTP helpers

function httpRequest(method, urlPath, timeoutMs = 4000) {
  return new Promise((resolve, reject) => {
    const req = http.request(
      { host: CDP_HOST, port: CDP_PORT, path: urlPath, method, timeout: timeoutMs },
      (res) => {
        const chunks = [];
        res.on('data', (c) => chunks.push(c));
        res.on('end', () => {
          const body = Buffer.concat(chunks).toString('utf8');
          if (res.statusCode && res.statusCode >= 200 && res.statusCode < 300) {
            resolve(body);
          } else {
            reject(new Error(`CDP HTTP ${res.statusCode}: ${body.slice(0, 160)}`));
          }
        });
      }
    );
    req.on('error', reject);
    req.on('timeout', () => {
      req.destroy(new Error('CDP HTTP timeout'));
    });
    req.end();
  });
}

async function getJson(urlPath) {
  const raw = await httpRequest('GET', urlPath);
  return JSON.parse(raw);
}

async function isCdpAlive() {
  try {
    await getJson('/json/version');
    return true;
  } catch {
    return false;
  }
}

function findChromiumBinary() {
  const prefix = process.env.PREFIX || path.join(process.env.HOME || '/data/user/0/com.agy/files', 'usr');
  const candidates = [
    path.join(prefix, 'bin', 'chromium'),
    path.join(prefix, 'bin', 'chromium-browser'),
    path.join(prefix, 'bin', 'google-chrome'),
  ];
  for (const c of candidates) {
    try {
      fs.accessSync(c, fs.constants.X_OK);
      return c;
    } catch {}
  }
  return null;
}

function runEnsureChromium() {
  return new Promise((resolve) => {
    execFile('/system/bin/sh', [ENSURE_CHROMIUM_SH], { timeout: 15000 }, (err) => {
      resolve(!err);
    });
  });
}

async function ensureBrowserReady() {
  if (await isCdpAlive()) {
    return { ready: true };
  }
  const hasChrome = !!findChromiumBinary();
  if (!hasChrome && process.platform !== 'win32') {
    return {
      ready: false,
      reason: 'Chromium is not installed in Android userspace yet.',
      installCmd: 'pkg update && pkg install nodejs chromium',
    };
  }
  if (fs.existsSync(ENSURE_CHROMIUM_SH) && process.platform !== 'win32') {
    await runEnsureChromium();
    if (await isCdpAlive()) {
      return { ready: true };
    }
  }
  return {
    ready: false,
    reason: `Could not reach Chromium CDP at http://${CDP_HOST}:${CDP_PORT}.`,
    installCmd: 'pkg update && pkg install nodejs chromium',
  };
}

// ------------------------------------------------ Minimal RFC 6455 CDP WS

class CdpSocket {
  constructor(wsUrl, targetId) {
    this.wsUrl = wsUrl;
    this.targetId = targetId;
    this.socket = null;
    this.buf = Buffer.alloc(0);
    this.fragChunks = [];
    this.nextId = 1;
    this.pending = new Map();
    this.closed = false;
  }

  connect() {
    return new Promise((resolve, reject) => {
      const u = new URL(this.wsUrl);
      const port = Number(u.port || 80);
      const host = u.hostname;
      const reqPath = (u.pathname || '/') + (u.search || '');
      const key = crypto.randomBytes(16).toString('base64');

      const sock = net.createConnection({ host, port }, () => {
        const headers = [
          `GET ${reqPath} HTTP/1.1`,
          `Host: ${host}:${port}`,
          'Upgrade: websocket',
          'Connection: Upgrade',
          `Sec-WebSocket-Key: ${key}`,
          'Sec-WebSocket-Version: 13',
          `Origin: http://${CDP_HOST}:${CDP_PORT}`,
          '',
          '',
        ].join('\r\n');
        sock.write(headers);
      });

      this.socket = sock;
      let upgraded = false;
      let headerBuf = Buffer.alloc(0);

      const onError = (err) => {
        this.cleanup(err);
        if (!upgraded) reject(err);
      };

      sock.on('error', onError);
      sock.on('close', () => this.cleanup(new Error('CDP WebSocket closed')));

      sock.on('data', (chunk) => {
        if (!upgraded) {
          headerBuf = Buffer.concat([headerBuf, chunk]);
          const sep = headerBuf.indexOf('\r\n\r\n');
          if (sep === -1) return;
          const head = headerBuf.subarray(0, sep).toString('utf8');
          const rest = headerBuf.subarray(sep + 4);
          if (!/^HTTP\/1\.1 101 /i.test(head)) {
            const err = new Error(`CDP WS handshake failed: ${head.split('\r\n')[0]}`);
            sock.destroy();
            reject(err);
            return;
          }
          upgraded = true;
          if (rest.length > 0) {
            this.buf = Buffer.concat([this.buf, rest]);
            this.drainFrames();
          }
          resolve();
        } else {
          this.buf = Buffer.concat([this.buf, chunk]);
          this.drainFrames();
        }
      });
    });
  }

  sendRawFrame(opcode, payloadBuf) {
    if (this.closed || !this.socket || this.socket.destroyed) {
      throw new Error('CDP socket closed');
    }
    const len = payloadBuf.length;
    const mask = crypto.randomBytes(4);
    let head;
    if (len < 126) {
      head = Buffer.alloc(2);
      head[0] = 0x80 | opcode;
      head[1] = 0x80 | len;
    } else if (len < 65536) {
      head = Buffer.alloc(4);
      head[0] = 0x80 | opcode;
      head[1] = 0x80 | 126;
      head.writeUInt16BE(len, 2);
    } else {
      head = Buffer.alloc(10);
      head[0] = 0x80 | opcode;
      head[1] = 0x80 | 127;
      head.writeBigUInt64BE(BigInt(len), 2);
    }
    const masked = Buffer.allocUnsafe(len);
    for (let i = 0; i < len; i++) {
      masked[i] = payloadBuf[i] ^ mask[i & 3];
    }
    this.socket.write(Buffer.concat([head, mask, masked]));
  }

  drainFrames() {
    while (this.buf.length >= 2) {
      const b0 = this.buf[0];
      const b1 = this.buf[1];
      const fin = (b0 & 0x80) !== 0;
      const opcode = b0 & 0x0f;
      const masked = (b1 & 0x80) !== 0;
      let payloadLen = b1 & 0x7f;
      let offset = 2;

      if (payloadLen === 126) {
        if (this.buf.length < 4) return;
        payloadLen = this.buf.readUInt16BE(2);
        offset = 4;
      } else if (payloadLen === 127) {
        if (this.buf.length < 10) return;
        payloadLen = Number(this.buf.readBigUInt64BE(2));
        offset = 10;
      }
      const maskLen = masked ? 4 : 0;
      if (this.buf.length < offset + maskLen + payloadLen) return;

      let payload = this.buf.subarray(offset + maskLen, offset + maskLen + payloadLen);
      if (masked) {
        const mk = this.buf.subarray(offset, offset + 4);
        const unmasked = Buffer.allocUnsafe(payloadLen);
        for (let i = 0; i < payloadLen; i++) {
          unmasked[i] = payload[i] ^ mk[i & 3];
        }
        payload = unmasked;
      } else {
        payload = Buffer.from(payload);
      }
      this.buf = this.buf.subarray(offset + maskLen + payloadLen);

      if (opcode === 0x8) {
        this.close();
        return;
      }
      if (opcode === 0x9) {
        try { this.sendRawFrame(0xA, payload); } catch {}
        continue;
      }
      if (opcode === 0xA) continue;

      if (opcode === 0x1 || opcode === 0x2 || opcode === 0x0) {
        this.fragChunks.push(payload);
        if (fin) {
          const full = Buffer.concat(this.fragChunks).toString('utf8');
          this.fragChunks = [];
          this.onMessage(full);
        }
      }
    }
  }

  onMessage(text) {
    let msg;
    try {
      msg = JSON.parse(text);
    } catch {
      return;
    }
    if (msg.id !== undefined && this.pending.has(msg.id)) {
      const entry = this.pending.get(msg.id);
      this.pending.delete(msg.id);
      clearTimeout(entry.timer);
      if (msg.error) {
        entry.reject(new Error(msg.error.message || JSON.stringify(msg.error)));
      } else {
        entry.resolve(msg.result || {});
      }
    }
  }

  send(method, params = {}, timeoutMs = 10000) {
    return new Promise((resolve, reject) => {
      const id = this.nextId++;
      const timer = setTimeout(() => {
        this.pending.delete(id);
        reject(new Error(`CDP timeout: ${method}`));
      }, timeoutMs);
      this.pending.set(id, { resolve, reject, timer });
      try {
        const body = Buffer.from(JSON.stringify({ id, method, params }), 'utf8');
        this.sendRawFrame(0x1, body);
      } catch (err) {
        clearTimeout(timer);
        this.pending.delete(id);
        reject(err);
      }
    });
  }

  cleanup(err) {
    if (this.closed) return;
    this.closed = true;
    for (const [, entry] of this.pending) {
      clearTimeout(entry.timer);
      entry.reject(err || new Error('CDP closed'));
    }
    this.pending.clear();
    if (activeCdp === this) activeCdp = null;
  }

  close() {
    this.cleanup(new Error('CDP closed'));
    try { this.socket && this.socket.destroy(); } catch {}
  }
}

// ------------------------------------------------------------ Target mgmt

async function listPageTargets() {
  const all = await getJson('/json/list');
  return all.filter((t) => t && t.type === 'page' && t.webSocketDebuggerUrl);
}

async function createPageTarget(url = 'about:blank') {
  const enc = encodeURIComponent(url);
  let raw;
  try {
    raw = await httpRequest('PUT', `/json/new?${enc}`);
  } catch {
    raw = await httpRequest('GET', `/json/new?${enc}`);
  }
  return JSON.parse(raw);
}

async function closePageTarget(targetId) {
  try {
    await httpRequest('GET', `/json/close/${encodeURIComponent(targetId)}`);
  } catch {}
  if (activeCdp && activeCdp.targetId === targetId) {
    activeCdp.close();
  }
  if (activeTargetId === targetId) {
    activeTargetId = null;
  }
}

// Stealth pre-load: runs before any page script in every navigation on this target.
const STEALTH_JS = `(() => {
  const safeDefine = (obj, prop, getter) => {
    try { Object.defineProperty(obj, prop, { get: getter, configurable: true }); } catch {}
  };
  safeDefine(Navigator.prototype, 'webdriver', () => undefined);
  try {
    if (!window.chrome) window.chrome = {};
    if (!window.chrome.runtime) window.chrome.runtime = {};
  } catch {}
  const langs = ['th-TH', 'th', 'en-US', 'en'];
  safeDefine(Navigator.prototype, 'languages', () => langs);
  safeDefine(Navigator.prototype, 'language', () => 'th-TH');
  safeDefine(Navigator.prototype, 'platform', () => 'Linux x86_64');
  const glPatch = (proto) => {
    if (!proto || !proto.getParameter) return;
    const orig = proto.getParameter;
    proto.getParameter = function (param) {
      if (param === 37445) return 'Google Inc. (Intel)';
      if (param === 37446) return 'ANGLE (Intel, Intel(R) UHD Graphics 630 (CFL GT2), OpenGL 4.6 (Core Profile) Mesa 24.0.0)';
      return orig.call(this, param);
    };
  };
  try { glPatch(window.WebGLRenderingContext && WebGLRenderingContext.prototype); } catch {}
  try { glPatch(window.WebGL2RenderingContext && WebGL2RenderingContext.prototype); } catch {}
  try {
    if (navigator.permissions && navigator.permissions.query) {
      const origQuery = navigator.permissions.query.bind(navigator.permissions);
      navigator.permissions.query = (params) => {
        if (params && params.name === 'notifications' && typeof Notification !== 'undefined' && Notification.permission === 'denied') {
          return Promise.resolve({ state: 'prompt', onchange: null });
        }
        return origQuery(params);
      };
    }
  } catch {}
  try {
    if (navigator.pdfViewerEnabled === false) {
      Object.defineProperty(Navigator.prototype, 'pdfViewerEnabled', { get: () => true, configurable: true });
    }
  } catch {}
})();`;

async function installStealth(cdp) {
  if (cdp.__stealthInstalled) return;
  cdp.__stealthInstalled = true;
  try {
    await cdp.send('Page.addScriptToEvaluateOnNewDocument', { source: STEALTH_JS, runImmediately: true });
  } catch {
    try { await cdp.send('Page.addScriptToEvaluateOnNewDocument', { source: STEALTH_JS }); } catch {}
  }
  try { await cdp.send('Runtime.evaluate', { expression: STEALTH_JS, awaitPromise: false }); } catch {}
}

async function getCdpForTarget(requestedTargetId) {
  let pages = await listPageTargets();
  if (pages.length === 0) {
    const created = await createPageTarget('about:blank');
    pages = [created];
  }
  let target =
    (requestedTargetId && pages.find((p) => p.id === requestedTargetId)) ||
    (activeTargetId && pages.find((p) => p.id === activeTargetId)) ||
    pages[0];

  activeTargetId = target.id;
  if (activeCdp && !activeCdp.closed && activeCdp.targetId === target.id) {
    return { cdp: activeCdp, target, pages };
  }
  if (activeCdp) {
    activeCdp.close();
  }
  const cdp = new CdpSocket(target.webSocketDebuggerUrl, target.id);
  await cdp.connect();
  activeCdp = cdp;
  try { await cdp.send('Page.enable'); } catch {}
  await installStealth(cdp);
  return { cdp, target, pages };
}

function normalizeUrl(input) {
  const raw = String(input || '').trim();
  if (!raw) return '';
  if (/^(https?|about|file|data):/i.test(raw)) return raw;
  if (/^(localhost|127\.|10\.|192\.168\.|172\.(1[6-9]|2\d|3[01])\.)/i.test(raw)) {
    return 'http://' + raw;
  }
  if (/^[a-zA-Z0-9.-]+:\d+/.test(raw)) {
    return 'http://' + raw;
  }
  if (/\s/.test(raw) || !raw.includes('.')) {
    return 'https://www.google.com/search?q=' + encodeURIComponent(raw);
  }
  return 'https://' + raw;
}

const delay = (ms) => new Promise((r) => setTimeout(r, ms));

async function captureState(requestedTargetId, quality = 62) {
  const status = await ensureBrowserReady();
  if (!status.ready) {
    return {
      ready: false,
      reason: status.reason,
      installCmd: status.installCmd,
      cdpUrl: `http://${CDP_HOST}:${CDP_PORT}`,
      tabs: [],
    };
  }

  const { cdp, target, pages } = await getCdpForTarget(requestedTargetId);

  let width = viewportState.width;
  let height = viewportState.height;
  try {
    const metrics = await cdp.send('Page.getLayoutMetrics');
    const vis = metrics.cssVisualViewport || metrics.visualViewport || metrics.layoutViewport;
    if (vis && vis.clientWidth && vis.clientHeight) {
      width = Math.round(vis.clientWidth);
      height = Math.round(vis.clientHeight);
    }
  } catch {}

  let url = target.url || 'about:blank';
  let title = target.title || 'New Tab';
  try {
    const nav = await cdp.send('Page.getNavigationHistory');
    const cur = nav.entries && nav.entries[nav.currentIndex];
    if (cur) {
      url = cur.url || url;
      title = cur.title || title;
    }
  } catch {}

  let frameBase64 = '';
  try {
    const shot = await cdp.send('Page.captureScreenshot', {
      format: 'jpeg',
      quality: Math.max(30, Math.min(90, Number(quality) || 62)),
      fromSurface: true,
    });
    frameBase64 = shot.data || '';
  } catch {}

  return {
    ready: true,
    cdpUrl: `http://${CDP_HOST}:${CDP_PORT}`,
    activeTargetId: target.id,
    url,
    title,
    width,
    height,
    mobile: viewportState.mobile,
    frameBase64,
    tabs: pages.map((p) => ({
      id: p.id,
      title: p.title || p.url || 'Tab',
      url: p.url || '',
    })),
    ts: Date.now(),
  };
}

// ------------------------------------------------------------ Key mapping

const SPECIAL_KEYS = {
  Enter: { key: 'Enter', code: 'Enter', windowsVirtualKeyCode: 13, text: '\r' },
  Backspace: { key: 'Backspace', code: 'Backspace', windowsVirtualKeyCode: 8 },
  Tab: { key: 'Tab', code: 'Tab', windowsVirtualKeyCode: 9 },
  Escape: { key: 'Escape', code: 'Escape', windowsVirtualKeyCode: 27 },
  ArrowUp: { key: 'ArrowUp', code: 'ArrowUp', windowsVirtualKeyCode: 38 },
  ArrowDown: { key: 'ArrowDown', code: 'ArrowDown', windowsVirtualKeyCode: 40 },
  ArrowLeft: { key: 'ArrowLeft', code: 'ArrowLeft', windowsVirtualKeyCode: 37 },
  ArrowRight: { key: 'ArrowRight', code: 'ArrowRight', windowsVirtualKeyCode: 39 },
  Space: { key: ' ', code: 'Space', windowsVirtualKeyCode: 32, text: ' ' },
};

// ------------------------------------------------------------ Tool handlers

async function handleOpenLiveBrowser(args = {}) {
  const status = await ensureBrowserReady();
  if (!status.ready) {
    const sc = {
      ready: false,
      reason: status.reason,
      installCmd: status.installCmd,
      cdpUrl: `http://${CDP_HOST}:${CDP_PORT}`,
      tabs: [],
    };
    return {
      content: [{ type: 'text', text: `${status.reason} Run: ${status.installCmd}` }],
      structuredContent: sc,
    };
  }

  const { cdp } = await getCdpForTarget(args.targetId);

  if (typeof args.mobile === 'boolean') {
    viewportState = args.mobile
      ? { width: 390, height: 844, mobile: true }
      : { width: 1024, height: 720, mobile: false };
    try {
      await cdp.send('Emulation.setDeviceMetricsOverride', {
        width: viewportState.width,
        height: viewportState.height,
        deviceScaleFactor: args.mobile ? 2 : 1,
        mobile: viewportState.mobile,
      });
    } catch {}
  }

  if (args.url) {
    const dest = normalizeUrl(args.url);
    if (dest) {
      await cdp.send('Page.navigate', { url: dest });
      await delay(550);
    }
  }

  const state = await captureState(activeTargetId);
  return {
    content: [
      {
        type: 'text',
        text: `Live Browser ready (${state.tabs.length} tab(s), active: ${state.url}). Shared CDP endpoint: ${state.cdpUrl}`,
      },
    ],
    structuredContent: state,
  };
}

async function handleNavigate(args = {}) {
  const status = await ensureBrowserReady();
  if (!status.ready) {
    return {
      content: [{ type: 'text', text: status.reason }],
      structuredContent: { ready: false, reason: status.reason, installCmd: status.installCmd, tabs: [] },
    };
  }

  const action = String(args.action || 'goto');
  if (action === 'new_tab') {
    const dest = args.url ? normalizeUrl(args.url) : 'about:blank';
    const created = await createPageTarget('about:blank');
    activeTargetId = created.id;
    if (activeCdp) activeCdp.close();
    // Connect and install stealth before navigating the new tab to its destination.
    const { cdp } = await getCdpForTarget(created.id);
    if (dest && dest !== 'about:blank') {
      await cdp.send('Page.navigate', { url: dest });
      await delay(500);
    } else {
      await delay(150);
    }
  } else if (action === 'close_tab') {
    const targetToClose = args.targetId || activeTargetId;
    if (targetToClose) {
      await closePageTarget(targetToClose);
    }
    await delay(150);
  } else if (action === 'switch_tab') {
    if (args.targetId) {
      activeTargetId = args.targetId;
      try {
        const { cdp } = await getCdpForTarget(args.targetId);
        await cdp.send('Page.bringToFront');
      } catch {}
    }
  } else {
    const { cdp } = await getCdpForTarget(args.targetId);
    if (action === 'goto' && args.url) {
      const dest = normalizeUrl(args.url);
      if (dest) {
        await cdp.send('Page.navigate', { url: dest });
        await delay(500);
      }
    } else if (action === 'reload') {
      await cdp.send('Page.reload', { ignoreCache: !!args.ignoreCache });
      await delay(450);
    } else if (action === 'stop') {
      await cdp.send('Page.stopLoading');
    } else if (action === 'back' || action === 'forward') {
      const hist = await cdp.send('Page.getNavigationHistory');
      const nextIdx = hist.currentIndex + (action === 'back' ? -1 : 1);
      if (hist.entries && nextIdx >= 0 && nextIdx < hist.entries.length) {
        await cdp.send('Page.navigateToHistoryEntry', { entryId: hist.entries[nextIdx].id });
        await delay(450);
      }
    }
  }

  const state = await captureState(activeTargetId);
  return {
    content: [{ type: 'text', text: `Live Browser ${action}: ${state.url}` }],
    structuredContent: state,
  };
}

async function handleInput(args = {}) {
  const status = await ensureBrowserReady();
  if (!status.ready) {
    return {
      content: [{ type: 'text', text: status.reason }],
      structuredContent: { ready: false, reason: status.reason, installCmd: status.installCmd, tabs: [] },
    };
  }

  const { cdp } = await getCdpForTarget(args.targetId);
  const type = String(args.type || '');
  const x = Math.round(Number(args.x) || 0);
  const y = Math.round(Number(args.y) || 0);

  if (type === 'click' || type === 'dblclick' || type === 'rightclick') {
    const button = type === 'rightclick' ? 'right' : 'left';
    const clickCount = type === 'dblclick' ? 2 : 1;
    await cdp.send('Input.dispatchMouseEvent', { type: 'mouseMoved', x, y, button: 'none', clickCount: 0 });
    await cdp.send('Input.dispatchMouseEvent', { type: 'mousePressed', x, y, button, clickCount });
    await cdp.send('Input.dispatchMouseEvent', { type: 'mouseReleased', x, y, button, clickCount });
    await delay(220);
  } else if (type === 'scroll') {
    const deltaX = Number(args.deltaX) || 0;
    const deltaY = Number(args.deltaY) || 0;
    await cdp.send('Input.dispatchMouseEvent', {
      type: 'mouseWheel',
      x: x || Math.round(viewportState.width / 2),
      y: y || Math.round(viewportState.height / 2),
      deltaX,
      deltaY,
    });
    await delay(140);
  } else if (type === 'text') {
    const text = String(args.text || '');
    if (text.length > 0) {
      await cdp.send('Input.insertText', { text });
      await delay(120);
    }
  } else if (type === 'key') {
    const def = SPECIAL_KEYS[args.key];
    if (def) {
      await cdp.send('Input.dispatchKeyEvent', {
        type: def.text ? 'keyDown' : 'rawKeyDown',
        key: def.key,
        code: def.code,
        windowsVirtualKeyCode: def.windowsVirtualKeyCode,
        nativeVirtualKeyCode: def.windowsVirtualKeyCode,
        text: def.text,
      });
      await cdp.send('Input.dispatchKeyEvent', {
        type: 'keyUp',
        key: def.key,
        code: def.code,
        windowsVirtualKeyCode: def.windowsVirtualKeyCode,
        nativeVirtualKeyCode: def.windowsVirtualKeyCode,
      });
      await delay(180);
    }
  } else if (type === 'viewport') {
    const mobile = !!args.mobile;
    const width = Math.max(320, Math.min(1920, Number(args.width) || (mobile ? 390 : 1024)));
    const height = Math.max(400, Math.min(1440, Number(args.height) || (mobile ? 844 : 720)));
    viewportState = { width, height, mobile };
    await cdp.send('Emulation.setDeviceMetricsOverride', {
      width,
      height,
      deviceScaleFactor: mobile ? 2 : 1,
      mobile,
    });
    await delay(220);
  }

  const state = await captureState(activeTargetId);
  return {
    content: [{ type: 'text', text: `Input ${type} dispatched.` }],
    structuredContent: state,
  };
}

// ------------------------------------------------------------ MCP definitions

const TOOLS = [
  {
    name: 'open_live_browser',
    title: 'Live Browser',
    description:
      'Open the interactive Live Browser panel (MCP App) connected to the shared local ARM64 Chromium CDP session (127.0.0.1:9222). Allows watching agent navigation in real time and taking over to click, scroll, log in, or access LAN/localhost pages.',
    inputSchema: {
      type: 'object',
      properties: {
        url: {
          type: 'string',
          description: 'Optional URL to navigate to (supports https://, http://, localhost, and LAN 192.168.x.x).',
        },
        mobile: {
          type: 'boolean',
          description: 'Optional viewport mode: true for mobile (390x844), false for desktop (1024x720).',
        },
      },
    },
    _meta: {
      ui: { resourceUri: APP_URI },
      'com.google.antigravity/ui': {
        entrypoints: [
          { type: 'aux_pane', title: 'Live Browser' },
          { type: 'global', title: 'Live Browser' },
        ],
      },
    },
  },
  {
    name: 'live_browser_navigate',
    title: 'Navigate Live Browser',
    description: 'Navigate the shared Live Browser session (goto URL, back, forward, reload, new_tab, close_tab, switch_tab).',
    inputSchema: {
      type: 'object',
      properties: {
        action: {
          type: 'string',
          enum: ['goto', 'back', 'forward', 'reload', 'stop', 'new_tab', 'close_tab', 'switch_tab'],
        },
        url: { type: 'string' },
        targetId: { type: 'string' },
        ignoreCache: { type: 'boolean' },
      },
    },
    _meta: { ui: { visibility: ['model', 'app'] } },
  },
  {
    name: 'live_browser_frame',
    title: 'Fetch Live Browser Frame',
    description: 'App-only tool: fetches the latest JPEG viewport frame and tab list from the shared Chromium CDP session.',
    inputSchema: {
      type: 'object',
      properties: {
        targetId: { type: 'string' },
        quality: { type: 'number' },
      },
    },
    _meta: { ui: { visibility: ['app'] } },
  },
  {
    name: 'live_browser_input',
    title: 'Dispatch Live Browser Input',
    description: 'App-only tool: forwards touch/mouse clicks, scrolling, text typing, special keys, and viewport mode changes to Chromium via CDP.',
    inputSchema: {
      type: 'object',
      properties: {
        type: {
          type: 'string',
          enum: ['click', 'dblclick', 'rightclick', 'scroll', 'text', 'key', 'viewport'],
        },
        x: { type: 'number' },
        y: { type: 'number' },
        deltaX: { type: 'number' },
        deltaY: { type: 'number' },
        text: { type: 'string' },
        key: { type: 'string' },
        width: { type: 'number' },
        height: { type: 'number' },
        mobile: { type: 'boolean' },
        targetId: { type: 'string' },
      },
      required: ['type'],
    },
    _meta: { ui: { visibility: ['app'] } },
  },
];

// ------------------------------------------------------------ JSON-RPC stdio

function sendJson(obj) {
  process.stdout.write(JSON.stringify(obj) + '\n');
}

async function handleRequest(msg) {
  const { id, method, params } = msg;
  if (id === undefined) return; // Notification

  try {
    if (method === 'initialize') {
      sendJson({
        jsonrpc: '2.0',
        id,
        result: {
          protocolVersion: (params && params.protocolVersion) || '2024-11-05',
          capabilities: { tools: {}, resources: {} },
          serverInfo: SERVER_INFO,
        },
      });
      return;
    }

    if (method === 'ping') {
      sendJson({ jsonrpc: '2.0', id, result: {} });
      return;
    }

    if (method === 'tools/list') {
      sendJson({ jsonrpc: '2.0', id, result: { tools: TOOLS } });
      return;
    }

    if (method === 'resources/list') {
      sendJson({
        jsonrpc: '2.0',
        id,
        result: {
          resources: [
            {
              uri: APP_URI,
              name: 'Live Browser',
              description: 'Interactive live viewport for the shared ARM64 Chromium CDP session.',
              mimeType: 'text/html;profile=mcp-app',
              _meta: { ui: { prefersBorder: false } },
            },
          ],
        },
      });
      return;
    }

    if (method === 'resources/read') {
      const uri = params && params.uri;
      if (uri !== APP_URI) {
        sendJson({
          jsonrpc: '2.0',
          id,
          error: { code: -32602, message: `Unknown resource URI: ${uri}` },
        });
        return;
      }
      const html = fs.readFileSync(UI_HTML_PATH, 'utf8');
      sendJson({
        jsonrpc: '2.0',
        id,
        result: {
          contents: [
            {
              uri: APP_URI,
              mimeType: 'text/html;profile=mcp-app',
              text: html,
              _meta: { ui: { prefersBorder: false } },
            },
          ],
        },
      });
      return;
    }

    if (method === 'tools/call') {
      const name = params && params.name;
      const args = (params && params.arguments) || {};
      let result;
      if (name === 'open_live_browser') {
        result = await handleOpenLiveBrowser(args);
      } else if (name === 'live_browser_frame') {
        const st = await captureState(args.targetId, args.quality);
        result = {
          content: [{ type: 'text', text: st.ready ? `${st.title} (${st.url})` : (st.reason || 'Unavailable') }],
          structuredContent: st,
        };
      } else if (name === 'live_browser_navigate') {
        result = await handleNavigate(args);
      } else if (name === 'live_browser_input') {
        result = await handleInput(args);
      } else {
        sendJson({
          jsonrpc: '2.0',
          id,
          error: { code: -32601, message: `Unknown tool: ${name}` },
        });
        return;
      }
      sendJson({ jsonrpc: '2.0', id, result });
      return;
    }

    sendJson({
      jsonrpc: '2.0',
      id,
      error: { code: -32601, message: `Method not found: ${method}` },
    });
  } catch (err) {
    sendJson({
      jsonrpc: '2.0',
      id,
      result: {
        isError: true,
        content: [{ type: 'text', text: `Live Browser error: ${err && err.message ? err.message : String(err)}` }],
        structuredContent: {
          ready: false,
          reason: err && err.message ? err.message : String(err),
          installCmd: 'pkg update && pkg install nodejs chromium',
          tabs: [],
        },
      },
    });
  }
}

const rl = readline.createInterface({ input: process.stdin, crlfDelay: Infinity });
rl.on('line', (line) => {
  const trimmed = line.trim();
  if (!trimmed) return;
  let msg;
  try {
    msg = JSON.parse(trimmed);
  } catch {
    return;
  }
  handleRequest(msg);
});

process.on('SIGINT', () => {
  if (activeCdp) activeCdp.close();
  process.exit(0);
});
process.on('SIGTERM', () => {
  if (activeCdp) activeCdp.close();
  process.exit(0);
});
