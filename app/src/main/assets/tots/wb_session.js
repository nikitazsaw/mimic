// Mimic: collects the WB Chat session on chat.wb.ru.
//
// Injected at document start on https://chat.wb.ru. The script observes the
// page's own requests (fetch/XHR) to learn the account access token and
// validation key, and exposes `window.__mimicWbChat.session()` returning
// `{"version":1,"user_id":…,"access_token":…,"validation_key":…}`.
// Once a token is known the script opens the privacy settings page, where the
// user confirms saving — without that the server side of the call is not
// accepted. The token never leaves the WebView except into the app's private
// session file.
(function () {
  'use strict';
  if (window !== window.top) return;
  var ORIGIN = 'https://chat.wb.ru';
  if (location.origin !== ORIGIN) return;

  var TOKEN_PATH = '/oauth-bff/api/v1/token';
  var PRIVACY_PATH = '/profile/privacySettings';
  var ACCOUNT_PATH = /^\/api\/platform\/v2\/users\/([^/]+)(?:\/|$)/;
  var ID_PATTERN = /^[A-Za-z0-9_.:-]{1,256}$/;
  var SECRET_PATTERN = /^[\x21-\x7e]+$/;
  var SESSION_LIMIT = 32768;
  var TICK_MS = 3000;
  var TOKEN_RETRY_MS = 5000;
  var TOKEN_ATTEMPTS = 6;

  var account = '';
  var token = '';
  var validationKey = '';
  var navigatedToPrivacy = false;
  var lastTokenAttemptAt = 0;
  var tokenAttempts = 0;

  function validSecret(value) {
    return typeof value === 'string' && value.length > 0 && SECRET_PATTERN.test(value);
  }

  function validId(value) {
    return typeof value === 'string' && value.length <= 256 &&
      value !== '.' && value !== '..' && ID_PATTERN.test(value);
  }

  function firstSecret(source, names) {
    for (var i = 0; i < names.length; i++) {
      var value = source[names[i]];
      if (typeof value === 'number' && Number.isSafeInteger(value) && value > 0) return String(value);
      if (validSecret(value)) return value;
    }
    return '';
  }

  function rememberToken(body) {
    if (!body || typeof body !== 'object') return;
    var access = firstSecret(body, ['accessToken', 'access_token', 'token']);
    var key = firstSecret(body, ['validationKey', 'validation_key']);
    var user = firstSecret(body, ['userId', 'user_id', 'wbid', 'wbUserId', 'accountId', 'account_id']);
    if (access) token = access;
    if (key) validationKey = key;
    if (user && validId(user)) account = user;
  }

  function rememberHeaders(headers) {
    if (!headers || typeof headers.get !== 'function') return;
    var authorization = headers.get('authorization') || '';
    var bearer = authorization.replace(/^Bearer\s+/i, '');
    if (validSecret(bearer)) token = bearer;
    var key = headers.get('x-wbid-sdk-validation-key');
    if (validSecret(key)) validationKey = key;
  }

  function jwtClaims() {
    try {
      var parts = token.split('.');
      if (parts.length < 2) return null;
      var base64 = parts[1].replace(/-/g, '+').replace(/_/g, '/');
      while (base64.length % 4) base64 += '=';
      var binary = atob(base64);
      var bytes = new Uint8Array(binary.length);
      for (var i = 0; i < binary.length; i++) bytes[i] = binary.charCodeAt(i);
      return JSON.parse(new TextDecoder('utf-8').decode(bytes));
    } catch (error) {
      return null;
    }
  }

  function accountFromToken() {
    if (validId(account)) return true;
    var claims = jwtClaims();
    if (!claims) return false;
    var names = ['sub', 'uid', 'userId', 'user_id', 'wbid', 'wbUserId', 'accountId', 'account_id'];
    for (var i = 0; i < names.length; i++) {
      var value = claims[names[i]];
      var text = typeof value === 'number' && Number.isSafeInteger(value) ? String(value) : value;
      if (validId(text)) {
        account = text;
        return true;
      }
    }
    return false;
  }

  function inspectRequest(url, method) {
    try {
      var parsed = new URL(url, document.baseURI);
      if (parsed.origin !== ORIGIN || parsed.username || parsed.password) return null;
      if (parsed.pathname === TOKEN_PATH) return { token: true, user: false };
      var match = ACCOUNT_PATH.exec(parsed.pathname);
      if (match) {
        var user = decodeURIComponent(match[1]);
        if (!validId(user)) return null;
        account = user;
        return { token: false, user: true };
      }
      if ((method || 'GET').toUpperCase() !== 'GET') return { token: false, user: false };
      return null;
    } catch (error) {
      return null;
    }
  }

  var nativeFetch = window.fetch;
  window.fetch = function (input, options) {
    var response = nativeFetch.apply(this, arguments);
    try {
      var url = input instanceof Request ? input.url : String(input);
      var method = (options && options.method) || (input instanceof Request ? input.method : 'GET');
      var info = inspectRequest(url, method);
      if (info) {
        var headers = new Headers(
          (options && options.headers) || (input instanceof Request ? input.headers : undefined)
        );
        response.then(function (result) {
          if (!result || result.status !== 200) return;
          rememberHeaders(headers);
          if (info.token) {
            return result.clone().json().then(rememberToken, function () {});
          }
        }).catch(function () {});
      }
    } catch (error) {
      // Observing a request must never break the page.
    }
    return response;
  };

  var xhrProto = XMLHttpRequest.prototype;
  var nativeOpen = xhrProto.open;
  var nativeSend = xhrProto.send;
  var nativeSetHeader = xhrProto.setRequestHeader;
  var watched = new WeakMap();

  xhrProto.open = function (method, url) {
    var result = nativeOpen.apply(this, arguments);
    try {
      var info = inspectRequest(String(url), method);
      if (info) watched.set(this, { info: info, headers: {} });
    } catch (error) {}
    return result;
  };

  xhrProto.setRequestHeader = function (name, value) {
    var result = nativeSetHeader.apply(this, arguments);
    try {
      var entry = watched.get(this);
      if (entry) entry.headers[String(name).toLowerCase()] = value;
    } catch (error) {}
    return result;
  };

  xhrProto.send = function () {
    var entry = watched.get(this);
    if (entry) {
      this.addEventListener('loadend', function () {
        try {
          if (this.status !== 200) return;
          var headerBag = {
            get: function (name) { return entry.headers[String(name).toLowerCase()] || null; },
          };
          rememberHeaders(headerBag);
          if (entry.info.token) {
            var text = this.responseType === 'json' ? JSON.stringify(this.response) : this.responseText;
            rememberToken(JSON.parse(text));
          }
        } catch (error) {}
      }, { once: true });
    }
    return nativeSend.apply(this, arguments);
  };

  function onPrivacyPage() {
    try {
      return location.origin === ORIGIN &&
        location.pathname.replace(/\/+$/, '') === PRIVACY_PATH;
    } catch (error) {
      return false;
    }
  }

  function requestToken() {
    if (tokenAttempts >= TOKEN_ATTEMPTS) return;
    var now = Date.now();
    if (now - lastTokenAttemptAt < TOKEN_RETRY_MS) return;
    lastTokenAttemptAt = now;
    tokenAttempts += 1;
    try {
      window.fetch(TOKEN_PATH, { credentials: 'include', cache: 'no-store' }).catch(function () {});
    } catch (error) {}
  }

  function tick() {
    if (!validSecret(token)) {
      requestToken();
      return;
    }
    if (!onPrivacyPage() && !navigatedToPrivacy) {
      navigatedToPrivacy = true;
      try {
        location.assign(ORIGIN + PRIVACY_PATH);
      } catch (error) {}
    }
  }

  function sessionJson() {
    if (!validSecret(token)) return '';
    if (!validId(account) && !accountFromToken()) return '';
    var session = { version: 1, user_id: account, access_token: token };
    if (validSecret(validationKey)) session.validation_key = validationKey;
    var serialized = JSON.stringify(session);
    return serialized.length <= SESSION_LIMIT ? serialized : '';
  }

  window.__mimicWbChat = {
    privacyPage: onPrivacyPage,
    session: sessionJson,
  };

  setInterval(tick, TICK_MS);
  setTimeout(tick, 0);
})();
