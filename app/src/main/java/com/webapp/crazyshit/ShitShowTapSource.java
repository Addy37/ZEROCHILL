package com.webapp.crazyshit;

import android.app.Activity;
import android.content.Context;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.webkit.CookieManager;
import android.webkit.JavascriptInterface;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;

import org.json.JSONObject;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Harvests the embedded Shit Show story list and returns normal CrazyShit permalinks.
 * The repository resolves those permalinks into playable streams later.
 */
final class ShitShowTapSource {
    private static final String PAGE = CrazyShitRepository.BASE + "shitshow/";
    private static final int MAX_CACHE = 80;
    private static final int TARGET_CACHE = 24;
    private static final long FIRST_BATCH_WAIT_MS = 6_500L;
    private static final long HARVEST_TIMEOUT_MS = 18_000L;
    private static final long PUMP_MS = 850L;

    private final Handler main = new Handler(Looper.getMainLooper());
    private final Object lock = new Object();
    private final ArrayDeque<NativeContentItem> ready = new ArrayDeque<>();
    private final Set<String> seenStoryUrls = new HashSet<>();

    private boolean warming;
    private long generation;
    private volatile boolean playbackProtected;
    private volatile WebView webView;
    private long harvestStartedAt;
    private volatile boolean harvestFailed;
    private volatile long harvestDiagnosticToken;

    void prewarm(Context context) {
        if (!playbackProtected && cachedCount() < 8) warm(context);
    }

    void setPlaybackProtected(boolean value) {
        if (playbackProtected == value) return;
        playbackProtected = value;
        if (value) main.post(() -> {
            if (!playbackProtected) return;
            // Keep harvested metadata, but release the hidden page's competing media requests.
            finishHarvest(webView);
        });
    }

    List<NativeContentItem> takeReadyBatch(int maxItems) {
        return drainReady(Math.max(0, maxItems));
    }

    List<NativeContentItem> takeBatchOrWarm(Context context, int maxItems) throws ShitTokSourcePool.Deferred {
        long diagnosticToken = ShitTokPoolDiagnostics.modeToken();
        ShitTokPoolDiagnostics.modeEvent(diagnosticToken, "showAttempts", 1);
        int requested = Math.max(0, maxItems);
        prewarm(context);
        ArrayList<NativeContentItem> result = drainReady(requested);
        if (!result.isEmpty() || requested == 0) {
            ShitTokPoolDiagnostics.modeEvent(diagnosticToken, "showRaw", result.size());
            return result;
        }
        if (playbackProtected || ShitShowPlayableResolver.hostActivity(context) == null) {
            ShitTokPoolDiagnostics.modeEvent(diagnosticToken,
                    playbackProtected ? "showProtected" : "showNoHost", 1);
            throw new ShitTokSourcePool.Deferred();
        }

        if (Looper.myLooper() != Looper.getMainLooper()) {
            long deadline = SystemClock.uptimeMillis() + FIRST_BATCH_WAIT_MS;
            synchronized (lock) {
                while (ready.isEmpty() && warming) {
                    long remaining = deadline - SystemClock.uptimeMillis();
                    if (remaining <= 0L) break;
                    try {
                        lock.wait(remaining);
                    } catch (InterruptedException interrupted) {
                        Thread.currentThread().interrupt();
                        break;
                    }
                }
                while (requested-- > 0 && !ready.isEmpty()) result.add(ready.removeFirst());
            }
        }
        ShitTokPoolDiagnostics.modeEvent(diagnosticToken, "showRaw", result.size());
        if (result.isEmpty()) {
            ShitTokPoolDiagnostics.modeEvent(diagnosticToken,
                    isWarming() ? "showHarvesting" : harvestFailed ? "showFailed" : "showEmpty", 1);
            if (isWarming() || playbackProtected) throw new ShitTokSourcePool.Deferred();
            if (harvestFailed) throw new IllegalStateException("ShitShow page failed");
        }
        return result;
    }

    void stop() {
        final WebView outgoing;
        synchronized (lock) { generation++; warming = false; outgoing = webView; lock.notifyAll(); }
        main.post(() -> { if (webView == outgoing) destroyWebView(); });
    }

    void releaseUnplayed(String url) { synchronized (lock) { seenStoryUrls.remove(url); } }

    void resetDeck() {
        // Keep process-level Shit Show history. Chaos has its own repeat protection too.
    }

    private ArrayList<NativeContentItem> drainReady(int maxItems) {
        ArrayList<NativeContentItem> result = new ArrayList<>();
        synchronized (lock) {
            int count = Math.max(0, maxItems);
            while (count-- > 0 && !ready.isEmpty()) result.add(ready.removeFirst());
        }
        return result;
    }

    private int cachedCount() {
        synchronized (lock) {
            return ready.size();
        }
    }

    private void warm(Context context) {
        Activity activity = ShitShowPlayableResolver.hostActivity(context);
        if (activity == null) return;
        synchronized (lock) {
            if (warming) return;
            warming = true;
        }
        long token;
        synchronized (lock) { token = generation; }
        java.lang.ref.WeakReference<Activity> host = new java.lang.ref.WeakReference<>(activity);
        main.post(() -> {
            synchronized (lock) { if (token != generation) return; }
            Activity current = host.get();
            if (current == null) setWarming(false); else startHarvest(current);
        });
    }

    private void startHarvest(Activity activity) {
        if (playbackProtected || activity.isFinishing() || activity.isDestroyed()) {
            setWarming(false);
            return;
        }

        destroyWebView();
        harvestStartedAt = System.currentTimeMillis();
        harvestFailed = false;
        harvestDiagnosticToken = ShitTokPoolDiagnostics.modeToken();

        WebView view = new WebView(activity);
        webView = view;
        view.setAlpha(0.01f);
        view.setImportantForAccessibility(WebView.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        view.setFocusable(false);
        view.setFocusableInTouchMode(false);

        ViewGroup host = activity.findViewById(android.R.id.content);
        if (host != null) {
            host.addView(view, 0, new FrameLayout.LayoutParams(dp(activity, 360), dp(activity, 640)));
        } else {
            view.layout(0, 0, dp(activity, 360), dp(activity, 640));
        }

        WebSettings settings = view.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setDatabaseEnabled(true);
        settings.setMediaPlaybackRequiresUserGesture(false);
        settings.setUseWideViewPort(true);
        settings.setLoadWithOverviewMode(false);
        settings.setJavaScriptCanOpenWindowsAutomatically(false);
        settings.setSupportMultipleWindows(false);
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE);
        try {
            settings.setUserAgentString(WebSettings.getDefaultUserAgent(activity));
        } catch (Exception ignored) {
        }
        try {
            CookieManager cookies = CookieManager.getInstance();
            cookies.setAcceptCookie(true);
            cookies.setAcceptThirdPartyCookies(view, true);
        } catch (Exception ignored) {
        }

        view.addJavascriptInterface(new Bridge(generation), "CSShitBridge");
        view.setWebViewClient(new WebViewClient() {
            @Override public void onReceivedError(WebView web, WebResourceRequest request,
                    android.webkit.WebResourceError error) {
                if (web == webView && request != null && request.isForMainFrame()) {
                    harvestFailed = true; finishHarvest(web);
                }
            }
            @Override public void onReceivedHttpError(WebView web, WebResourceRequest request,
                    android.webkit.WebResourceResponse response) {
                if (web == webView && request != null && request.isForMainFrame()) {
                    harvestFailed = true; finishHarvest(web);
                }
            }
            @Override
            public boolean shouldOverrideUrlLoading(WebView web, WebResourceRequest request) {
                if (request == null || request.getUrl() == null || !request.isForMainFrame()) return false;
                return blockExternalMainFrame(request.getUrl().toString());
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView web, String url) {
                return blockExternalMainFrame(url);
            }

            @Override
            public void onPageFinished(WebView web, String url) {
                if (webView != web || !isWarming()) return;
                harvestStories(web);
                schedulePump(web);
            }
        });

        view.loadUrl(PAGE);
        main.postDelayed(() -> {
            if (webView != view || !isWarming()) return;
            harvestStories(view);
            schedulePump(view);
        }, 1_500L);
    }

    private boolean blockExternalMainFrame(String value) {
        if (value == null || value.trim().isEmpty()) return true;
        if (isCrazyShitPage(value) || "about:blank".equalsIgnoreCase(value.trim())) return false;
        return true;
    }

    private void schedulePump(WebView view) {
        main.removeCallbacksAndMessages(view);
        main.postAtTime(() -> pump(view), view, SystemClock.uptimeMillis() + 250L);
    }

    private void pump(WebView view) {
        if (view == null || webView != view || !isWarming()) return;
        harvestStories(view);

        boolean enough = cachedCount() >= TARGET_CACHE;
        boolean timedOut = System.currentTimeMillis() - harvestStartedAt >= HARVEST_TIMEOUT_MS;
        if (enough || timedOut) {
            finishHarvest(view);
            return;
        }
        main.postAtTime(() -> pump(view), view, SystemClock.uptimeMillis() + PUMP_MS);
    }

    private void harvestStories(WebView view) {
        if (view != null) view.evaluateJavascript(HARVEST_STORIES_JS, null);
    }

    private void acceptStory(String raw) { acceptStory(raw, generation); }

    private void acceptStory(String raw, long token) {
        try {
            JSONObject json = new JSONObject(raw == null ? "{}" : raw);
            String pageUrl = cleanUrl(json.optString("page", ""));
            String direct = cleanUrl(json.optString("media", ""));
            String title = cleanTitle(json.optString("title", "Shit Show"));
            String poster = cleanUrl(json.optString("poster", ""));
            String views = cleanText(json.optString("views", ""));
            String comments = cleanText(json.optString("comments", ""));
            int mediaWidth = Math.max(0, json.optInt("width", 0));
            int mediaHeight = Math.max(0, json.optInt("height", 0));
            float aspectRatioHint = mediaWidth > 0 && mediaHeight > 0
                    ? (float) mediaWidth / (float) mediaHeight
                    : 0f;

            String itemUrl = "";
            if (isDirectMedia(direct)) itemUrl = direct;
            else if (isUsableStoryPage(pageUrl)) itemUrl = pageUrl;
            if (itemUrl.isEmpty()) {
                if (token == generation) ShitTokPoolDiagnostics.modeEvent(harvestDiagnosticToken, "showStoryInvalid", 1);
                return;
            }

            synchronized (lock) {
                if (token != generation) return;
                if (!seenStoryUrls.add(itemUrl)) {
                    ShitTokPoolDiagnostics.modeEvent(harvestDiagnosticToken, "showStoryDuplicate", 1);
                    return;
                }
                if (seenStoryUrls.size() > 8192) seenStoryUrls.clear();
                while (ready.size() >= MAX_CACHE) ready.removeLast();
                NativeContentItem item = new NativeContentItem(
                        NativeContentItem.KIND_MEDIA,
                        title,
                        itemUrl,
                        poster,
                        views,
                        "Shit Show",
                        comments,
                        "",
                        "",
                        0L,
                        aspectRatioHint
                );
                // The same harvested record supplies both fields. Keep playback keyed
                // by the original stream and retain only an individual story permalink.
                if (!itemUrl.equals(pageUrl) && SocialVideoReference.isShitShowStory(pageUrl))
                    item = item.withSourceMedia("", pageUrl);
                ready.addLast(item);
                ShitTokPoolDiagnostics.modeEvent(harvestDiagnosticToken, "showStoryAccepted", 1);
                lock.notifyAll();
            }
        } catch (Exception ignored) {
            if (token == generation) ShitTokPoolDiagnostics.modeEvent(harvestDiagnosticToken, "showStoryParseError", 1);
        }
    }

    private static boolean isUsableStoryPage(String value) {
        if (!isCrazyShitPage(value)) return false;
        try {
            Uri uri = Uri.parse(cleanUrl(value));
            String path = cleanText(uri.getPath()).toLowerCase(Locale.US);
            if (path.isEmpty() || "/".equals(path)) return false;
            String normalized = path.endsWith("/") ? path : path + "/";
            if ("/shitshow/".equals(normalized)
                    || "/categories/".equals(normalized)
                    || "/trending/".equals(normalized)
                    || "/videos/".equals(normalized)
                    || "/submissions/".equals(normalized)
                    || "/search/".equals(normalized)) {
                return false;
            }
            return true;
        } catch (Exception ignored) {
            return false;
        }
    }

    private static boolean isCrazyShitPage(String value) {
        try {
            Uri uri = Uri.parse(cleanUrl(value));
            String scheme = cleanText(uri.getScheme()).toLowerCase(Locale.US);
            String host = cleanText(uri.getHost()).toLowerCase(Locale.US);
            return ("http".equals(scheme) || "https".equals(scheme))
                    && ("crazyshit.com".equals(host) || "www.crazyshit.com".equals(host));
        } catch (Exception ignored) {
            return false;
        }
    }

    private static boolean isDirectMedia(String value) {
        String lower = cleanText(value).toLowerCase(Locale.US);
        if (!(lower.startsWith("http://") || lower.startsWith("https://"))) return false;
        return lower.contains(".mp4") || lower.contains(".webm") || lower.contains(".m4v")
                || lower.contains(".m3u8") || lower.contains(".mpd");
    }

    private static String cleanUrl(String value) {
        if (value == null) return "";
        String url = value.trim()
                .replace("\\/", "/")
                .replace("\\u0026", "&")
                .replace("&amp;", "&");
        if (url.startsWith("//")) return "https:" + url;
        if (url.startsWith("/")) return "https://crazyshit.com" + url;
        return url;
    }

    private static String cleanTitle(String value) {
        String text = cleanText(value);
        if (text.isEmpty() || text.equalsIgnoreCase("Swipe up for next video")) return "Shit Show";
        return text.length() > 120 ? text.substring(0, 120).trim() : text;
    }

    private static String cleanText(CharSequence value) {
        return value == null ? "" : value.toString().replaceAll("\\s+", " ").trim();
    }

    private void finishHarvest(WebView view) {
        if (view != null) main.removeCallbacksAndMessages(view);
        if (webView == view) destroyWebView();
        setWarming(false);
    }

    private void destroyWebView() {
        WebView old = webView;
        webView = null;
        if (old == null) return;
        main.removeCallbacksAndMessages(old);
        WindowLayerRemoval.runWhenSafe(old, false, () -> releaseWebView(old));
    }

    private static void releaseWebView(WebView old) {
        try {
            old.stopLoading();
            old.removeJavascriptInterface("CSShitBridge");
            old.setWebViewClient(null);
            ViewParent parent = old.getParent();
            if (parent instanceof ViewGroup) ((ViewGroup) parent).removeView(old);
            old.destroy();
        } catch (Exception ignored) {
        }
    }

    private boolean isWarming() {
        synchronized (lock) {
            return warming;
        }
    }

    private void setWarming(boolean value) {
        synchronized (lock) {
            warming = value;
            lock.notifyAll();
        }
    }

    private static int dp(Context context, int value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }

    private final class Bridge {
        private final long token;
        Bridge(long token) { this.token = token; }
        @JavascriptInterface
        public void onStory(String raw) {
            acceptStory(raw, token);
        }

        @JavascriptInterface
        public void onProbeError(String error) {
            if (token == generation) ShitTokPoolDiagnostics.modeEvent(harvestDiagnosticToken, "showScriptError", 1);
        }

        @JavascriptInterface
        public void onProbeState(String raw) {
            if (token != generation) return;
            try {
                JSONObject state = new JSONObject(raw);
                for (String field : new String[]{"arrays", "emitted", "inline", "parseErrors"}) {
                    int count = Math.max(0, Math.min(8192, state.optInt(field)));
                    if (count > 0) ShitTokPoolDiagnostics.modeEvent(harvestDiagnosticToken, "showScript_" + field, count);
                }
                ShitTokPoolDiagnostics.modeEvent(harvestDiagnosticToken, "showScriptPasses", 1);
            } catch (Exception ignored) {}
        }
    }

    private static final String HARVEST_STORIES_JS =
            "(function(){try{" +
            "function abs(v){try{return v?new URL(v,location.href).href:'';}catch(e){return String(v||'');}}" +
            "function str(v){return v==null?'':String(v);}" +
            "function first(o,ks){for(var i=0;i<ks.length;i++){var v=o&&o[ks[i]];if(v!=null&&v!=='')return v;}return '';}" +
            "function page(o){var v=first(o,['permalink','link','href','page','page_url','story_url']);if(!v){var u=o&&o.url;if(typeof u==='string'&&!/\\.(mp4|webm|m4v|m3u8|mpd)(\\?|#|$)/i.test(u))v=u;}return abs(v);}" +
            "function media(o){var v=first(o,['video','video_url','media','media_url','stream','stream_url','src','source','file']);if(typeof v==='object'&&v)v=first(v,['url','src','file','mp4','hls']);var s=abs(v);return /\\.(mp4|webm|m4v|m3u8|mpd)(\\?|#|$)/i.test(s)?s:'';}" +
            "function poster(o){var v=first(o,['poster','thumbnail','thumb','image','image_url','thumbnail_url','preview','cover']);if(typeof v==='object'&&v)v=first(v,['url','src','large','medium','small']);return abs(v);}" +
            "function dim(o,ks){var pools=[o&&o.video,o&&o.media,o&&o.source,o];for(var p=0;p<pools.length;p++){var v=first(pools[p],ks);var n=parseFloat(v);if(isFinite(n)&&n>0)return n;}return 0;}" +
            "function good(a){if(!Array.isArray(a)||!a.length)return false;var hits=0;for(var i=0;i<a.length&&i<10;i++){var o=a[i];if(o&&typeof o==='object'&&(o.permalink||o.id)&&(o.title||o.name||o.permalink))hits++;}return hits>0;}" +
            "var arrays=0,inline=0,parseErrors=0;" +
            "function emit(a){if(!good(a))return 0;arrays++;var n=0;for(var i=0;i<a.length&&i<80;i++){var o=a[i];if(!o||typeof o!=='object')continue;var p=page(o),m=media(o);if(!p&&!m)continue;CSShitBridge.onStory(JSON.stringify({page:p,media:m,title:str(first(o,['title','name','headline','caption'])||'Shit Show'),poster:poster(o),views:str(first(o,['views','view_count','viewCount','views_count'])),comments:str(first(o,['comments','comment_count','commentCount','comments_count'])),width:dim(o,['width','video_width','videoWidth','media_width','mediaWidth']),height:dim(o,['height','video_height','videoHeight','media_height','mediaHeight']),id:str(o.id||'')}));n++;}return n;}" +
            // Global let/const declarations are not window properties.
            "var sent=0;try{if(typeof _stories!=='undefined')sent+=emit(_stories);}catch(e){}" +
            "try{if(typeof stories!=='undefined')sent+=emit(stories);}catch(e){}" +
            "var names=['_stories','stories','shitshowStories','shitShowStories','storyList','story_list'];" +
            "for(var i=0;i<names.length&&!sent;i++){try{sent+=emit(window[names[i]]);}catch(e){}}" +
            "if(!sent){try{var ks=Object.keys(window);for(var j=0;j<ks.length&&j<2500;j++){var v;try{v=window[ks[j]];}catch(e){continue;}if(good(v)){sent+=emit(v);if(sent)break;}}}catch(e){}}" +
            // Restore the embedded story-array path from the original integration.
            // Parse data only; never evaluate a downloaded script body as code.
            "if(!sent){var ss=document.scripts||[],budget=1048576;for(var q=0;q<ss.length&&q<64&&!sent&&budget>0;q++){" +
            "if(ss[q].src)continue;var t=(ss[q].textContent||'').slice(0,Math.min(524288,budget));budget-=t.length;" +
            "var re=/\\b(?:_stories|stories|shitshowStories|shitShowStories|storyList|story_list)\\s*=\\s*\\[/g,mx;" +
            "while((mx=re.exec(t))&&!sent){var st=t.indexOf('[',mx.index),dep=0,quote='',esc=false,end=-1;" +
            "for(var z=st;z<t.length;z++){var c=t.charAt(z);if(quote){if(esc){esc=false;continue;}if(c==='\\\\'){esc=true;continue;}if(c===quote)quote='';continue;}" +
            "if(c==='\"'||c===\"'\"||c==='`'){quote=c;continue;}if(c==='[')dep++;else if(c===']'&&--dep===0){end=z;break;}}" +
            "if(end>st){try{var a=JSON.parse(t.slice(st,end+1));var n=emit(a);sent+=n;if(n)inline++;}catch(e){parseErrors++;}}}}}" +
            "CSShitBridge.onProbeState(JSON.stringify({arrays:arrays,emitted:sent,inline:inline,parseErrors:parseErrors}));" +
            "}catch(e){try{CSShitBridge.onProbeError(String(e&&e.stack||e));}catch(x){}}})();";
}
