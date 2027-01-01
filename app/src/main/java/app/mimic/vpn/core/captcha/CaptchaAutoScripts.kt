package app.mimic.vpn.core.captcha

/** JS-хуки для WebView: перехват результата проверки VK и TURN-кредов звонка. */
object CaptchaAutoScripts {
    fun desktopUserAgent(engineUserAgent: String): String {
        val chrome = Regex("Chrome/[0-9.]+").find(engineUserAgent)?.value ?: "Chrome/146.0.0.0"
        return "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) $chrome Safari/537.36"
    }

    /** Перехватывает `success_token` из ответа `captchaNotRobot.check`. */
    val captchaHook = """
        (function () {
          if (window.__mimicCaptchaHookInstalled) return;
          window.__mimicCaptchaHookInstalled = true;
          function receive(text) {
            try {
              var data = JSON.parse(text);
              var token = data && data.response && data.response.success_token;
              if (typeof token === 'string' && token.length > 0) {
                window.__mimicCaptchaToken = token;
                return;
              }
              if (data && data.response) {
                if (data.response.status) window.__mimicCaptchaStatus = String(data.response.status);
                if (data.response.show_captcha_type === 'slider') window.__mimicCaptchaFailure = 'slider';
              }
              if (data && data.error) window.__mimicCaptchaFailure = 'error';
            } catch (e) {}
          }
          function isCheck(url) {
            return String(url || '').indexOf('captchaNotRobot.check') !== -1;
          }
          var originalFetch = window.fetch;
          window.fetch = async function () {
            var response = await originalFetch.apply(this, arguments);
            try {
              if (response && isCheck(response.url)) {
                response.clone().text().then(receive);
              }
            } catch (e) {}
            return response;
          };
          var originalOpen = XMLHttpRequest.prototype.open;
          var originalSend = XMLHttpRequest.prototype.send;
          XMLHttpRequest.prototype.open = function (method, url) {
            this.__mimicUrl = String(url || '');
            return originalOpen.apply(this, arguments);
          };
          XMLHttpRequest.prototype.send = function () {
            var xhr = this;
            xhr.addEventListener('load', function () {
              try {
                if ((isCheck(xhr.responseURL) || isCheck(xhr.__mimicUrl)) &&
                    (!xhr.responseType || xhr.responseType === 'text')) {
                  receive(xhr.responseText);
                }
              } catch (e) {}
            });
            return originalSend.apply(this, arguments);
          };
          document.addEventListener('click', function (event) {
            try {
              if (event.target && event.target.closest &&
                  event.target.closest('.vkc__ModalCardBase-module__dismiss')) {
                window.__mimicCaptchaDismissed = true;
              }
            } catch (e) {}
          }, true);
        })();
    """.trimIndent()

    val captchaState = "JSON.stringify({" +
        "token: window.__mimicCaptchaToken || null, " +
        "failure: window.__mimicCaptchaFailure || null, " +
        "dismissed: !!window.__mimicCaptchaDismissed, " +
        "status: window.__mimicCaptchaStatus || ''})"

    /** Перехватывает объект `turn_server` из ответов VK API при вступлении в звонок. */
    val turnHook = """
        (function () {
          if (window.__mimicTurnHookInstalled) return;
          window.__mimicTurnHookInstalled = true;
          function emit(data) {
            if (!data) return;
            var ts = data.turn_server || (data.response && data.response.turn_server);
            if (ts && ts.username && ts.credential && ts.urls) {
              window.__mimicTurnServer = JSON.stringify(ts);
            }
          }
          var originalFetch = window.fetch;
          window.fetch = async function () {
            var response = await originalFetch.apply(this, arguments);
            try {
              var clone = response.clone();
              var text = await clone.text();
              if (text && text.indexOf('turn_server') !== -1) {
                try { emit(JSON.parse(text)); } catch (e) {}
              }
            } catch (e) {}
            return response;
          };
          var originalOpen = XMLHttpRequest.prototype.open;
          var originalSend = XMLHttpRequest.prototype.send;
          XMLHttpRequest.prototype.open = function (method, url) {
            this.__mimicUrl = url;
            return originalOpen.apply(this, arguments);
          };
          XMLHttpRequest.prototype.send = function () {
            var xhr = this;
            xhr.addEventListener('load', function () {
              try {
                if (!xhr.responseText || xhr.responseText.indexOf('turn_server') === -1) return;
                emit(JSON.parse(xhr.responseText));
              } catch (e) {}
            });
            return originalSend.apply(this, arguments);
          };
        })();
    """.trimIndent()

    /** Ищет и нажимает кнопку вступления в звонок на странице VK. */
    val turnJoinSetup = """
        (function () {
          if (window.__mimicJoinInstalled) return 'ready';
          window.__mimicJoinInstalled = true;
          var reject = ['открыть в приложении', 'open in app', 'open in the', 'скачать приложение'];
          var wanted = ['присоединиться', 'join', 'продолжить в браузере', 'continue in browser', 'войти в звонок', 'продолжить', 'continue'];
          function norm(s) { return (s || '').replace(/\s+/g, ' ').trim().toLowerCase(); }
          function score(el) {
            var text = norm(el.innerText || el.textContent || el.value || el.getAttribute('aria-label') || '');
            if (!text || text.length > 120) return -1;
            for (var i = 0; i < reject.length; i++) {
              if (text.indexOf(reject[i]) !== -1) return -1;
            }
            for (var j = 0; j < wanted.length; j++) {
              if (text === wanted[j]) return 100 - j;
              if (text.indexOf(wanted[j]) !== -1 && text.length <= 40) return 60 - j;
            }
            return -1;
          }
          function pick() {
            var nodes = document.querySelectorAll('button, a, [role="button"], input[type="button"], input[type="submit"], [class*="Button"]');
            var best = null;
            var bestScore = -1;
            for (var i = 0; i < nodes.length; i++) {
              var value = score(nodes[i]);
              if (value > bestScore) { best = nodes[i]; bestScore = value; }
            }
            return best;
          }
          window.__mimicJoinTry = function () {
            if (window.__mimicJoinDone) return '';
            var el = pick();
            if (!el) return '';
            try { el.scrollIntoView({block: 'center'}); } catch (e) {}
            try { el.click(); } catch (e) {}
            try {
              el.dispatchEvent(new MouseEvent('click', {bubbles: true, cancelable: true, view: window}));
            } catch (e) {}
            window.__mimicJoinDone = true;
            setTimeout(function () { window.__mimicJoinDone = false; }, 2500);
            return 'clicked';
          };
          return 'ready';
        })();
    """.trimIndent()

    val turnJoinTry = "(window.__mimicJoinTry && window.__mimicJoinTry()) || ''"

    val page404Check = "(function(){var t=document.body?document.body.innerText:'';" +
        "return (t.indexOf('Такой страницы нет')!==-1||t.indexOf('Страница не найдена')!==-1)?'404':'';})()"
}
