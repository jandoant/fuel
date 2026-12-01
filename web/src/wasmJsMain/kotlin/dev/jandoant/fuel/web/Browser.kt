package dev.jandoant.fuel.web

/*
 * The few browser calls the app needs, as small JavaScript snippets (Kotlin/Wasm `js()` interop).
 * Storage can be unavailable (private windows, blocked site data): every call fails soft.
 */

private fun jsGetItem(key: String): String? = js("{ try { return window.localStorage.getItem(key); } catch (e) { return null; } }")
private fun jsSetItem(key: String, value: String): Unit = js("{ try { window.localStorage.setItem(key, value); } catch (e) {} }")
private fun jsRemoveItem(key: String): Unit = js("{ try { window.localStorage.removeItem(key); } catch (e) {} }")

object Storage {
    fun get(key: String): String? = jsGetItem(key)
    fun set(key: String, value: String) = jsSetItem(key, value)
    fun remove(key: String) = jsRemoveItem(key)
}

/** Opens the file picker and hands over the chosen file's text. */
private fun jsPickTextFile(onText: (String) -> Unit, onError: (String) -> Unit): Unit = js(
    """{
      const input = document.createElement('input');
      input.type = 'file';
      input.accept = '.json,application/json';
      input.onchange = () => {
        const f = input.files && input.files[0];
        if (!f) return;
        f.text().then((t) => onText(t), (e) => onError(String(e)));
      };
      input.click();
    }""",
)

fun pickTextFile(onText: (String) -> Unit, onError: (String) -> Unit) = jsPickTextFile(onText, onError)

/** Runs [block] whenever the tab becomes visible again (to pull changes made on other devices). */
private fun jsOnVisible(block: () -> Unit): Unit = js("{ document.addEventListener('visibilitychange', () => { if (document.visibilityState === 'visible') block(); }); }")

fun onTabVisible(block: () -> Unit) = jsOnVisible(block)

fun currentOrigin(): String = js("window.location.origin")

private fun jsOpen(url: String): Unit = js("{ window.location.href = url; }")

fun openUrl(url: String) = jsOpen(url)
