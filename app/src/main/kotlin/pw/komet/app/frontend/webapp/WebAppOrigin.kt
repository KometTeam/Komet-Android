package pw.komet.app.frontend.webapp

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.net.URI

/**
 * The one origin a mini app's bridge answers: the launch address's, https only (the original's
 * `WebAppOriginPolicy`). A port the scheme implies is dropped, so `https://a.ru` and
 * `https://a.ru:443` are one origin.
 */
object WebAppOrigin {
    fun of(url: String?): String? {
        val uri = runCatching { URI(url ?: return null) }.getOrNull() ?: return null
        if (!uri.scheme.equals("https", ignoreCase = true)) return null
        val host = uri.host?.lowercase()?.takeIf { it.isNotEmpty() } ?: return null
        val port = uri.port.takeIf { it != -1 && it != 443 }
        return "https://$host" + (port?.let { ":$it" } ?: "")
    }

    fun same(url: String?, origin: String): Boolean = of(url) == origin

    /** Hands an answer to the page — only to the top document of [origin] — as MAX's `WebApp.sendEvent(method, data)`. */
    fun deliveryScript(origin: String, method: String, data: JsonObject, private: Boolean): String =
        "if (window === window.top && location.origin === ${JsonPrimitive(origin)}) " +
            "{ window.__kometWebAppDeliver(${JsonPrimitive(method)}, ${JsonPrimitive(data.toString())}, $private); }"

    /**
     * Defines what MAX's pages call — `WebViewHandler`, `PrivateWebViewHandler`, `AndroidPerf` —
     * and holds an answer until the page's `WebApp` (or `PrivateWebApp`) is there to take it.
     */
    const val SHIM: String = """
(function(){
  if (window.__kometWebAppBridge) { return; }
  window.__kometWebAppBridge = true;
  var pending = [];
  function box(priv){
    var b = priv ? window.PrivateWebApp : window.WebApp;
    return (b && typeof b.sendEvent === 'function') ? b : null;
  }
  function flush(){
    if (!pending.length) { return; }
    var keep = [];
    for (var i = 0; i < pending.length; i++) {
      var item = pending[i];
      var b = box(item[2]);
      if (!b) { keep.push(item); continue; }
      try { b.sendEvent(item[0], item[1]); } catch (e) {}
    }
    pending = keep;
  }
  setInterval(flush, 50);
  window.__kometWebAppDeliver = function(name, data, priv){
    pending.push([name, data, !!priv]);
    flush();
  };
  function post(name, data, priv){
    try {
      __kometWebAppNative.postMessage(JSON.stringify([String(name), data == null ? null : String(data), !!priv]));
    } catch (e) {}
  }
  window.WebViewHandler = {
    postEvent: function(name, data){ post(name, data, false); },
    resolveShare: function(){}
  };
  if (!window.AndroidPerf) { window.AndroidPerf = { trackFcp: function(){} }; }
})();
"""

    fun privateChannelScript(origin: String, enabled: Boolean): String {
        val action = if (!enabled) "delete window.PrivateWebViewHandler;" else """
            window.PrivateWebViewHandler = {
              postEvent: function(name, data) {
                __kometWebAppNative.postMessage(JSON.stringify([String(name), data == null ? null : String(data), true]));
              },
              resolveShare: function(){}
            };
        """.trimIndent()
        return "if (window === window.top && location.origin === ${JsonPrimitive(origin)}) { $action }"
    }
}
