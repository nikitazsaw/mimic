// Mimic: obtains a TURN assignment for the bound MAX group.
//
// Runs on the authenticated MAX page after max_shim.js opened the application
// socket. The script is evaluated as an async expression:
//   window.__mimicMax.request(158) -> call token
//   calls.okcdn.ru auth.anonymLogin -> start/join conversation -> ICE/TURN.
// `__GROUP__` is replaced with the JSON-encoded group id before evaluation.
(async function () {
  'use strict';
  var group = __GROUP__;
  var API_KEY = 'CNHIJPLGDIHBABABA';
  var ENDPOINT = 'https://calls.okcdn.ru/fb.do';

  if (!window.__mimicMax) return { ok: false, stage: 'shim' };

  for (var tries = 0; tries < 40; tries++) {
    if (window.__mimicMax.ready()) break;
    await new Promise(function (done) { setTimeout(done, 500); });
  }
  if (!window.__mimicMax.ready()) return { ok: false, stage: 'socket' };

  var callToken = '';
  try {
    var answer = await window.__mimicMax.request(158, {});
    callToken = (answer && answer.payload && answer.payload.token) || '';
  } catch (error) {
    return { ok: false, stage: 'call-token: ' + String(error).slice(0, 120) };
  }
  if (!callToken) return { ok: false, stage: 'call-token: empty' };

  function uuid() {
    return (crypto && crypto.randomUUID)
      ? crypto.randomUUID()
      : 'xxxxxxxx-xxxx-4xxx-yxxx-xxxxxxxxxxxx'.replace(/[xy]/g, function (ch) {
        var r = Math.random() * 16 | 0;
        var v = ch === 'x' ? r : (r & 0x3 | 0x8);
        return v.toString(16);
      });
  }

  async function calls(fields) {
    var body = new URLSearchParams();
    body.set('format', 'JSON');
    body.set('application_key', API_KEY);
    Object.keys(fields).forEach(function (key) { body.set(key, fields[key]); });
    var response = await fetch(ENDPOINT, {
      method: 'POST',
      headers: { 'Content-Type': 'application/x-www-form-urlencoded' },
      body: body.toString(),
    });
    return response.json();
  }

  var sessionKey = '';
  try {
    var login = await calls({
      method: 'auth.anonymLogin',
      session_data: JSON.stringify({
        auth_token: callToken,
        client_type: 'SDK_JS',
        client_version: '1.1',
        device_id: uuid(),
        version: 3,
      }),
    });
    sessionKey = (login && login.session_key) || '';
  } catch (error) {
    return { ok: false, stage: 'calls-login' };
  }
  if (!sessionKey) return { ok: false, stage: 'calls-login' };

  function parseGrant(ice) {
    var turn = ice && (ice.turn_server || (ice.turn_servers || [])[0] || null);
    var stun = ice && (ice.stun_server || (ice.stun_servers || [])[0] || null);
    if (!turn) return null;
    var urls = Array.isArray(turn.urls)
      ? turn.urls
      : (typeof turn.urls === 'string' ? turn.urls.split(',') : []);
    var stunUrls = [];
    if (stun) {
      stunUrls = (Array.isArray(stun.urls) ? stun.urls : [stun.urls])
        .map(function (item) { return String(item).trim(); })
        .filter(function (item) { return item.indexOf('stun:') === 0; });
    }
    return {
      conversation_id: null,
      username: turn.username || turn.user || '',
      password: turn.credential || turn.password || '',
      urls: urls
        .map(function (item) { return String(item).trim(); })
        .filter(function (item) {
          return item.indexOf('turn:') === 0 && item.toLowerCase().indexOf('transport=tcp') < 0;
        }),
      stun: stunUrls,
    };
  }

  async function grantFor(conversationId) {
    try {
      await calls({
        method: 'vchat.joinConversation',
        conversationId: conversationId,
        isVideo: 'false',
        session_key: sessionKey,
        payload: JSON.stringify({ is_video: false }),
      });
    } catch (error) {
      // The account is already in this call — expected on a repeated grant.
    }
    var ice;
    try {
      ice = await calls({
        method: 'vchat.getConversationParams',
        conversationId: conversationId,
        session_key: sessionKey,
      });
    } catch (error) {
      return { ok: false, stage: 'params' };
    }
    var grant = parseGrant(ice);
    if (!grant || !grant.username || !grant.password || !grant.urls.length) {
      return { ok: false, stage: 'turn' };
    }
    grant.conversation_id = conversationId;
    return { ok: true, grant: grant };
  }

  var conversationId = uuid();
  try {
    var started = await calls({
      method: 'vchat.startConversation',
      conversationId: conversationId,
      isVideo: 'false',
      protocolVersion: '5',
      session_key: sessionKey,
      payload: JSON.stringify({ is_video: false, chat_id: group }),
    });
    if (started && typeof started.id === 'string' && started.id.length === 36) {
      conversationId = started.id;
    } else if (started && typeof started.conversationId === 'string' && started.conversationId.length === 36) {
      conversationId = started.conversationId;
    }
  } catch (error) {
    return { ok: false, stage: 'call' };
  }

  var first = await grantFor(conversationId);
  if (!first.ok) return first;
  var second = await grantFor(conversationId);
  var assignments = [first.grant];
  if (second.ok) assignments.push(second.grant);
  return { ok: true, assignments: assignments };
})()
