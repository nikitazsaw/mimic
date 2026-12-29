// Mimic: MAX WebSocket shim for the hidden MAX page.
//
// MAX allows a single application socket per account, so the ToTS core cannot
// open its own connection. This script is injected before the MAX bundle,
// wraps window.WebSocket to remember the oneme.ru socket, and exposes a tiny
// request API (`window.__mimicMax`) that sends a frame with the given opcode
// and resolves with the decoded MessagePack payload.
(function () {
  'use strict';
  if (window.__mimicMax) return;

  var NativeSocket = window.WebSocket;
  var state = { socket: null, seq: 40000, pending: {} };
  var MAX_FRAME = 10;

  function utf8Decode(bytes) {
    return new TextDecoder('utf-8').decode(bytes);
  }

  function utf8Encode(text) {
    return Array.prototype.slice.call(new TextEncoder().encode(text));
  }

  // ── Minimal MessagePack ────────────────────────────────────────────────
  function Decoder(bytes) {
    this.bytes = bytes;
    this.pos = 0;
  }

  Decoder.prototype.need = function (count) {
    if (this.pos + count > this.bytes.length) throw new Error('msgpack: truncated');
  };

  Decoder.prototype.u8 = function () {
    this.need(1);
    return this.bytes[this.pos++];
  };

  Decoder.prototype.u16 = function () {
    this.need(2);
    var value = (this.bytes[this.pos] << 8) | this.bytes[this.pos + 1];
    this.pos += 2;
    return value;
  };

  Decoder.prototype.u32 = function () {
    this.need(4);
    var b = this.bytes;
    var p = this.pos;
    var value = ((b[p] << 24) | (b[p + 1] << 16) | (b[p + 2] << 8) | b[p + 3]) >>> 0;
    this.pos += 4;
    return value;
  };

  Decoder.prototype.slice = function (count) {
    this.need(count);
    var part = this.bytes.subarray(this.pos, this.pos + count);
    this.pos += count;
    return part;
  };

  Decoder.prototype.string = function (count) {
    return utf8Decode(this.slice(count));
  };

  Decoder.prototype.array = function (count) {
    var out = new Array(count);
    for (var i = 0; i < count; i++) out[i] = this.read();
    return out;
  };

  Decoder.prototype.map = function (count) {
    var out = {};
    for (var i = 0; i < count; i++) {
      var key = this.read();
      out[String(key)] = this.read();
    }
    return out;
  };

  Decoder.prototype.read = function () {
    var b = this.u8();
    if (b <= 0x7f) return b;
    if (b >= 0xe0) return b - 0x100;
    if (b >= 0xa0 && b <= 0xbf) return this.string(b & 0x1f);
    if (b >= 0x90 && b <= 0x9f) return this.array(b & 0x0f);
    if (b >= 0x80 && b <= 0x8f) return this.map(b & 0x0f);
    switch (b) {
      case 0xc0: return null;
      case 0xc2: return false;
      case 0xc3: return true;
      case 0xc4: return Array.prototype.slice.call(this.slice(this.u8()));
      case 0xc5: return Array.prototype.slice.call(this.slice(this.u16()));
      case 0xc6: return Array.prototype.slice.call(this.slice(this.u32()));
      case 0xca: {
        var f32 = new DataView(this.slice(4).slice().buffer).getFloat32(0);
        return f32;
      }
      case 0xcb: {
        var raw = this.slice(8);
        var copy = new Uint8Array(8);
        copy.set(raw);
        return new DataView(copy.buffer).getFloat64(0);
      }
      case 0xcc: return this.u8();
      case 0xcd: return this.u16();
      case 0xce: return this.u32();
      case 0xcf: {
        var high = this.u32();
        var low = this.u32();
        return high * 4294967296 + low;
      }
      case 0xd0: {
        var v8 = this.u8();
        return v8 > 127 ? v8 - 256 : v8;
      }
      case 0xd1: {
        var v16 = this.u16();
        return v16 > 32767 ? v16 - 65536 : v16;
      }
      case 0xd2: return this.u32() | 0;
      case 0xd3: {
        var hi = this.u32() | 0;
        var lo = this.u32();
        return hi * 4294967296 + lo;
      }
      case 0xd4: return this.fixExt(1);
      case 0xd5: return this.fixExt(2);
      case 0xd6: return this.fixExt(4);
      case 0xd7: return this.fixExt(8);
      case 0xd8: return this.fixExt(16);
      case 0xd9: return this.string(this.u8());
      case 0xda: return this.string(this.u16());
      case 0xdb: return this.string(this.u32());
      case 0xdc: return this.array(this.u16());
      case 0xdd: return this.array(this.u32());
      case 0xde: return this.map(this.u16());
      case 0xdf: return this.map(this.u32());
      case 0xc7: { this.u8(); return this.string(this.u8()); }
      case 0xc8: { this.u8(); return this.string(this.u16()); }
      case 0xc9: { this.u8(); return this.string(this.u32()); }
      default: throw new Error('msgpack: unsupported type ' + b);
    }
  };

  Decoder.prototype.fixExt = function (size) {
    this.u8();
    return this.string(size);
  };

  function encode(value, out) {
    out = out || [];
    if (value === null || value === undefined) {
      out.push(0xc0);
    } else if (typeof value === 'boolean') {
      out.push(value ? 0xc3 : 0xc2);
    } else if (typeof value === 'number') {
      if (Number.isInteger(value)) {
        if (value >= 0 && value < 128) {
          out.push(value);
        } else if (value < 0 && value >= -32) {
          out.push(value & 0xff);
        } else if (value >= 0 && value <= 0xffff) {
          out.push(0xcd, (value >> 8) & 0xff, value & 0xff);
        } else if (value >= 0 && value <= 0xffffffff) {
          out.push(0xce, (value >>> 24) & 0xff, (value >>> 16) & 0xff, (value >>> 8) & 0xff, value & 0xff);
        } else {
          var big = BigInt(Math.round(value));
          out.push(0xd3);
          for (var shift = 56n; shift >= 0n; shift -= 8n) out.push(Number((big >> shift) & 0xffn));
        }
      } else {
        var view = new DataView(new ArrayBuffer(8));
        view.setFloat64(0, value);
        out.push(0xcb);
        for (var i = 0; i < 8; i++) out.push(view.getUint8(i));
      }
    } else if (typeof value === 'string') {
      var text = utf8Encode(value);
      if (text.length < 32) {
        out.push(0xa0 | text.length);
      } else if (text.length < 256) {
        out.push(0xd9, text.length);
      } else {
        out.push(0xda, (text.length >> 8) & 0xff, text.length & 0xff);
      }
      for (var t = 0; t < text.length; t++) out.push(text[t]);
    } else if (Array.isArray(value)) {
      if (value.length < 16) {
        out.push(0x90 | value.length);
      } else {
        out.push(0xdc, (value.length >> 8) & 0xff, value.length & 0xff);
      }
      for (var a = 0; a < value.length; a++) encode(value[a], out);
    } else if (typeof value === 'object') {
      var keys = Object.keys(value);
      if (keys.length < 16) {
        out.push(0x80 | keys.length);
      } else {
        out.push(0xde, (keys.length >> 8) & 0xff, keys.length & 0xff);
      }
      for (var k = 0; k < keys.length; k++) {
        encode(keys[k], out);
        encode(value[keys[k]], out);
      }
    } else {
      out.push(0xc0);
    }
    return out;
  }

  // ── LZ4 block decompression ────────────────────────────────────────────
  function lz4Decompress(src) {
    var out = [];
    var i = 0;
    while (i < src.length) {
      var token = src[i++];
      var literals = token >> 4;
      if (literals === 15) {
        var extra;
        do {
          extra = src[i++];
          literals += extra;
        } while (extra === 255);
      }
      for (var l = 0; l < literals; l++) out.push(src[i++]);
      if (i >= src.length) break;
      var offset = src[i] | (src[i + 1] << 8);
      i += 2;
      var length = (token & 15) + 4;
      if ((token & 15) === 15) {
        var add;
        do {
          add = src[i++];
          length += add;
        } while (add === 255);
      }
      var start = out.length - offset;
      if (start < 0) throw new Error('lz4: bad offset');
      for (var m = 0; m < length; m++) out.push(out[start + m]);
    }
    return Uint8Array.from(out);
  }

  // ── MAX binary frames ──────────────────────────────────────────────────
  function onMessage(event) {
    var data = event.data;
    if (!(data instanceof ArrayBuffer)) return;
    var frame = new Uint8Array(data);
    if (frame.length < 10 || frame[0] !== MAX_FRAME) return;
    var seq = (frame[2] << 8) | frame[3];
    var waiter = state.pending[seq];
    if (!waiter) return;
    delete state.pending[seq];
    var cmd = frame[1];
    var opcode = (frame[4] << 8) | frame[5];
    var flag = frame[6];
    var length = (frame[7] << 16) | (frame[8] << 8) | frame[9];
    var body = frame.subarray(10, 10 + length);
    try {
      if (flag !== 0) body = lz4Decompress(body);
      var smp = new Decoder(body);
      var payload = body.length ? smp.read() : {};
      if (cmd === 1) {
        waiter.resolve({ opcode: opcode, payload: payload });
      } else if (cmd === 3) {
        var reason = payload && payload.error ? JSON.stringify(payload.error) : String(opcode);
        waiter.reject('refused: ' + reason);
      } else {
        waiter.resolve({ opcode: opcode, payload: {} });
      }
    } catch (error) {
      waiter.reject('decode: ' + (error && error.message ? error.message : String(error)));
    }
  }

  function onClose(event) {
    if (state.socket === this) state.socket = null;
    var keys = Object.keys(state.pending);
    for (var i = 0; i < keys.length; i++) {
      var waiter = state.pending[keys[i]];
      if (waiter) waiter.reject('socket closed');
    }
    state.pending = {};
  }

  function MimicWebSocket(url, protocols) {
    var socket = protocols === undefined ? new NativeSocket(url) : new NativeSocket(url, protocols);
    if (String(url).indexOf('oneme.ru') >= 0) {
      state.socket = socket;
      socket.addEventListener('message', onMessage);
      socket.addEventListener('close', onClose);
    }
    return socket;
  }

  MimicWebSocket.prototype = NativeSocket.prototype;
  ['CONNECTING', 'OPEN', 'CLOSING', 'CLOSED'].forEach(function (name) {
    MimicWebSocket[name] = NativeSocket[name];
  });
  window.WebSocket = MimicWebSocket;

  window.__mimicMax = {
    ready: function () {
      return !!state.socket && state.socket.readyState === 1;
    },
    request: function (opcode, payload) {
      return new Promise(function (resolve, reject) {
        var socket = state.socket;
        if (!socket || socket.readyState !== 1) {
          reject('socket is not open');
          return;
        }
        var seq = state.seq++;
        var body = encode(payload || {});
        var frame = [
          MAX_FRAME,
          0,
          (seq >> 8) & 0xff,
          seq & 0xff,
          (opcode >> 8) & 0xff,
          opcode & 0xff,
          (body.length >>> 24) & 0xff,
          (body.length >>> 16) & 0xff,
          (body.length >>> 8) & 0xff,
          body.length & 0xff,
        ].concat(body);
        state.pending[seq] = { resolve: resolve, reject: reject };
        setTimeout(function () {
          if (state.pending[seq]) {
            delete state.pending[seq];
            reject('opcode ' + opcode + ' timed out');
          }
        }, 20000);
        socket.send(Uint8Array.from(frame));
      });
    },
    _codec: { encode: encode, Decoder: Decoder, lz4Decompress: lz4Decompress },
  };
})();
