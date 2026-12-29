#!/usr/bin/env node
// Unit tests for the Node-runnable JS assets of the ToTS integration:
//   app/src/main/assets/tots/max_shim.js   (MessagePack/LZ4/frames)
//   app/src/main/assets/tots/max_turn.js   (TURN assignment flow)
//   app/src/main/assets/tots/wb_session.js (WB Chat session collector)
import { readFileSync } from 'node:fs';
import { dirname, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';
import vm from 'node:vm';
import assert from 'node:assert/strict';

const root = resolve(dirname(fileURLToPath(import.meta.url)), '..');
const asset = (name) => readFileSync(resolve(root, 'app/src/main/assets/tots', name), 'utf8');

const tests = [];
const test = (name, fn) => tests.push({ name, fn });

function runShim(t) {
  const listeners = { message: [], close: [] };
  class FakeSocket {
    constructor(url, protocols) {
      this.url = url;
      this.readyState = 1;
      this.sent = [];
      this.listeners = listeners;
    }
    addEventListener(type, fn) {
      listeners[type].push(fn);
    }
    send(data) {
      this.sent.push(data);
    }
  }
  FakeSocket.CONNECTING = 0;
  FakeSocket.OPEN = 1;
  FakeSocket.CLOSING = 2;
  FakeSocket.CLOSED = 3;
  const window = { WebSocket: FakeSocket };
  const sandbox = {
    window,
    TextEncoder,
    TextDecoder,
    DataView,
    Uint8Array,
    ArrayBuffer,
    Promise,
    setTimeout: (fn, ms) => t && t.setTimeout(fn, ms),
    clearTimeout,
    console,
    BigInt,
  };
  vm.createContext(sandbox);
  vm.runInContext(asset('max_shim.js'), sandbox);
  return { window, listeners, FakeSocket };
}

test('max_shim: messagepack round-trip', () => {
  const { window } = runShim();
  const { encode, Decoder } = window.__mimicMax._codec;
  const value = { a: 1, b: -7, c: 'hello', d: [1, 2, true, null], e: { nested: 300 }, f: 2.5 };
  const bytes = new Uint8Array(encode(value));
  const decoded = JSON.parse(JSON.stringify(new Decoder(bytes).read()));
  assert.deepEqual(decoded, value);
  assert.equal(new Decoder(new Uint8Array(encode('x'.repeat(40)))).read(), 'x'.repeat(40));
});

test('max_shim: lz4 block decompression', () => {
  const { window } = runShim();
  const { lz4Decompress } = window.__mimicMax._codec;
  // token: 4 literals + match of 4 bytes at offset 4 -> "abcdabcd"
  const block = Uint8Array.from([0x40, 0x61, 0x62, 0x63, 0x64, 0x04, 0x00]);
  assert.equal(Buffer.from(lz4Decompress(block)).toString(), 'abcdabcd');
});

test('max_shim: request/response frame', async () => {
  const timers = [];
  const { window, listeners } = runShim({ setTimeout: (fn) => timers.push(fn) });
  const socket = new window.WebSocket('wss://oneme.ru/ws');
  assert.equal(window.__mimicMax.ready(), true);
  const pending = window.__mimicMax.request(158, { probe: true });
  assert.equal(socket.sent.length, 1);
  const sent = socket.sent[0];
  assert.equal(sent[0], 10);
  const seq = (sent[2] << 8) | sent[3];
  const opcode = (sent[4] << 8) | sent[5];
  assert.equal(opcode, 158);
  const { encode } = window.__mimicMax._codec;
  const body = new Uint8Array(encode({ token: 'call-token' }));
  const frame = new Uint8Array(10 + body.length);
  frame[0] = 10;
  frame[1] = 1;
  frame[2] = (seq >> 8) & 0xff;
  frame[3] = seq & 0xff;
  frame[4] = (opcode >> 8) & 0xff;
  frame[5] = opcode & 0xff;
  frame[6] = 0;
  frame[7] = 0;
  frame[8] = (body.length >> 8) & 0xff;
  frame[9] = body.length & 0xff;
  frame.set(body, 10);
  listeners.message.forEach((fn) => fn({ data: frame.buffer }));
  const answer = await pending;
  assert.equal(answer.opcode, 158);
  assert.equal(answer.payload.token, 'call-token');
});

test('max_turn: assignment flow', async () => {
  const window = {
    __mimicMax: {
      ready: () => true,
      request: async (opcode, payload) => {
        assert.equal(opcode, 158);
        return { opcode, payload: { token: 'call-token' } };
      },
    },
  };
  const methods = [];
  const fetchMock = async (url, options) => {
    assert.equal(url, 'https://calls.okcdn.ru/fb.do');
    const form = new URLSearchParams(options.body);
    assert.equal(form.get('application_key'), 'CNHIJPLGDIHBABABA');
    methods.push(form.get('method'));
    const method = form.get('method');
    if (method === 'auth.anonymLogin') {
      const sessionData = JSON.parse(form.get('session_data'));
      assert.equal(sessionData.auth_token, 'call-token');
      return { json: async () => ({ session_key: 'session-key' }) };
    }
    if (method === 'vchat.startConversation') {
      return { json: async () => ({ id: '11111111-1111-4111-8111-111111111111' }) };
    }
    if (method === 'vchat.joinConversation') return { json: async () => ({}) };
    if (method === 'vchat.getConversationParams') {
      return {
        json: async () => ({
          turn_server: {
            urls: ['turn:a.example:3478?transport=udp', 'turn:a.example:3478?transport=tcp'],
            username: '2000000000:sess',
            credential: 'pw',
          },
          stun_server: { urls: ['stun:a.example:3478'] },
        }),
      };
    }
    throw new Error('unexpected method ' + method);
  };
  const sandbox = {
    window,
    fetch: fetchMock,
    URLSearchParams,
    crypto: { randomUUID: () => '22222222-2222-4222-8222-222222222222' },
    setTimeout,
    Promise,
    console,
  };
  vm.createContext(sandbox);
  const script = asset('max_turn.js').replaceAll('__GROUP__', JSON.stringify('-80425095163241'));
  const result = await vm.runInContext(`(${script})`, sandbox);
  assert.equal(result.ok, true);
  assert.equal(result.assignments.length, 2);
  for (const grant of result.assignments) {
    assert.equal(grant.conversation_id, '11111111-1111-4111-8111-111111111111');
    assert.equal(grant.username, '2000000000:sess');
    assert.deepEqual(grant.urls, ['turn:a.example:3478?transport=udp']);
    assert.deepEqual(grant.stun, ['stun:a.example:3478']);
  }
  assert.deepEqual(methods, [
    'auth.anonymLogin',
    'vchat.startConversation',
    'vchat.joinConversation',
    'vchat.getConversationParams',
    'vchat.joinConversation',
    'vchat.getConversationParams',
  ]);
});

test('wb_session: collects token and navigates to privacy settings', async () => {
  const location = {
    origin: 'https://chat.wb.ru',
    pathname: '/',
    href: 'https://chat.wb.ru/',
    assign(url) {
      this.href = url;
      const parsed = new URL(url);
      this.pathname = parsed.pathname;
    },
  };
  const intervals = [];
  const window = {};
  window.top = window;
  const nativeFetch = async (input) => {
    if (String(input) === '/oauth-bff/api/v1/token') {
      return {
        status: 200,
        clone() {
          return {
            json: async () => ({
              accessToken: 'header.payload.sig',
              validationKey: 'validation-1',
              userId: 'wb-client-0001',
            }),
          };
        },
      };
    }
    throw new Error('unexpected fetch ' + input);
  };
  window.fetch = nativeFetch;
  class XHR {
    open() {}
    setRequestHeader() {}
    send() {}
  }
  class HeadersStub {
    constructor() {
      this.map = {};
    }
    get(name) {
      return this.map[name] || null;
    }
  }
  const sandbox = {
    window,
    location,
    document: { baseURI: 'https://chat.wb.ru/' },
    fetch: nativeFetch,
    Request: function Request() {},
    Headers: HeadersStub,
    XMLHttpRequest: XHR,
    atob: (value) => Buffer.from(value, 'base64').toString('binary'),
    TextDecoder,
    URL,
    WeakMap,
    setInterval: (fn, ms) => intervals.push({ fn, ms }),
    setTimeout: (fn) => { sandbox._timeout = fn; },
    Date,
    JSON,
    Math,
    console,
  };
  vm.createContext(sandbox);
  vm.runInContext(asset('wb_session.js'), sandbox);
  const api = sandbox.window.__mimicWbChat;
  assert.ok(api, 'window.__mimicWbChat is exposed');
  assert.equal(api.privacyPage(), false);
  assert.equal(api.session(), '');

  // Let the script issue its token request through the wrap
  const pending = sandbox.window.fetch('/oauth-bff/api/v1/token', { credentials: 'include' });
  await pending;
  await new Promise((done) => setTimeout(done, 0));
  await new Promise((done) => setTimeout(done, 0));

  const session = JSON.parse(api.session());
  assert.deepEqual(session, {
    version: 1,
    user_id: 'wb-client-0001',
    access_token: 'header.payload.sig',
    validation_key: 'validation-1',
  });
  const tick = intervals[0].fn;
  tick();
  assert.equal(location.pathname, '/profile/privacySettings');
  assert.equal(api.privacyPage(), true);
});

let failed = 0;
for (const { name, fn } of tests) {
  try {
    await fn();
    console.log('ok   -', name);
  } catch (error) {
    failed += 1;
    console.error('FAIL -', name);
    console.error(error);
  }
}
if (failed > 0) {
  console.error(`\n${failed} of ${tests.length} tests failed`);
  process.exit(1);
}
console.log(`\n${tests.length} tests passed`);
