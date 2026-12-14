package app.archivetune.microg.extension;

import android.graphics.Bitmap;
import android.net.Uri;
import android.net.http.SslError;
import android.os.Build;
import android.util.Log;
import android.webkit.RenderProcessGoneDetail;
import android.webkit.SslErrorHandler;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebView;
import android.webkit.WebViewClient;

/**
 * Keeps the login page on the web.
 *
 * Once signed in, the YouTube Music mobile site keeps trying to leave the page for the YouTube Music app
 * ("intent://" and "vnd.youtube.music://" links) or its Play Store listing. A WebView that does not stop those tries
 * to load them, fails, and bounces back: the page flickers constantly, the account menu cannot be used, and an app
 * that reads cookies from the WebView's current address when you confirm (Vivi Music 7.0.4) can read them while
 * the page sits on one of those addresses and fail with "Login failed".
 *
 * ArchiveTune's login page already refuses these links itself, so this only steps in when the app's WebViewClient
 * does not handle link loading at all. It then wraps that client: every callback goes to it unchanged, except that
 * links leaving the web, or to YouTube Music's Play Store listing, are refused.
 */
public final class LoginWebViewGuard {
    private static final String YOUTUBE_MUSIC_PACKAGE = "com.google.android.apps.youtube.music";

    private LoginWebViewGuard() {
    }

    /** Called with the login WebView before anything is loaded. Must never throw. */
    static void install(WebView webView) {
        try {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return; // getWebViewClient() needs Android 8.0
            WebViewClient current = webView.getWebViewClient();
            if (current instanceof GuardedClient || handlesLinks(current)) return;

            webView.setWebViewClient(new GuardedClient(current));
            Log.i(MicroGAuth.TAG, "login page: refusing links that leave the web");
        } catch (Throwable t) {
            Log.w(MicroGAuth.TAG, "could not guard the login page", t);
        }
    }

    /** True if the app's client decides about link loading itself (ArchiveTune does). */
    private static boolean handlesLinks(WebViewClient client) {
        try {
            Class<?> type = client.getClass();
            return type.getMethod("shouldOverrideUrlLoading", WebView.class, WebResourceRequest.class)
                    .getDeclaringClass() != WebViewClient.class
                    || type.getMethod("shouldOverrideUrlLoading", WebView.class, String.class)
                    .getDeclaringClass() != WebViewClient.class;
        } catch (Throwable t) {
            return true; // Unknown: leave the app alone.
        }
    }

    /** True for links the login page must not follow. */
    static boolean leavesTheWeb(Uri uri) {
        if (uri == null) return false;
        String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase();
        switch (scheme) {
            case "http":
            case "https":
                return "play.google.com".equalsIgnoreCase(uri.getHost())
                        && YOUTUBE_MUSIC_PACKAGE.equals(safeQueryParameter(uri, "id"));
            case "javascript":
            case "data":
            case "blob":
            case "about":
                return false;
            default:
                return true; // intent:, market:, vnd.youtube.music:, and anything else that is not a web page
        }
    }

    private static String safeQueryParameter(Uri uri, String name) {
        try {
            return uri.getQueryParameter(name);
        } catch (Throwable t) {
            return null;
        }
    }

    /** "scheme://host/path" without query or fragment, for logs. */
    static String describe(String url) {
        try {
            Uri uri = Uri.parse(url);
            return uri.getScheme() + "://" + uri.getHost() + uri.getPath();
        } catch (Throwable t) {
            return "(unreadable)";
        }
    }

    private static boolean refuse(Uri uri) {
        if (!leavesTheWeb(uri)) return false;
        Log.i(MicroGAuth.TAG, "login page: refused a link to " + uri.getScheme() + ":");
        return true;
    }

    /** Forwards everything to the app's own client, except links that leave the web. */
    private static final class GuardedClient extends WebViewClient {
        private final WebViewClient app;

        GuardedClient(WebViewClient app) {
            this.app = app;
        }

        @Override
        public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
            if (refuse(request.getUrl())) return true;
            return app.shouldOverrideUrlLoading(view, request);
        }

        @Override
        @SuppressWarnings("deprecation")
        public boolean shouldOverrideUrlLoading(WebView view, String url) {
            if (url != null && refuse(Uri.parse(url))) return true;
            return app.shouldOverrideUrlLoading(view, url);
        }

        @Override
        public void onPageStarted(WebView view, String url, Bitmap favicon) {
            // Diagnostics for login problems: host and path only, never the query (it can carry sign-in data).
            Log.i(MicroGAuth.TAG, "login page: loading " + describe(url));
            app.onPageStarted(view, url, favicon);
        }

        @Override
        public void onPageFinished(WebView view, String url) {
            app.onPageFinished(view, url);
        }

        @Override
        public void onPageCommitVisible(WebView view, String url) {
            app.onPageCommitVisible(view, url);
        }

        @Override
        public void doUpdateVisitedHistory(WebView view, String url, boolean isReload) {
            app.doUpdateVisitedHistory(view, url, isReload);
        }

        @Override
        public void onLoadResource(WebView view, String url) {
            app.onLoadResource(view, url);
        }

        @Override
        public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
            return app.shouldInterceptRequest(view, request);
        }

        @Override
        public void onReceivedError(WebView view, WebResourceRequest request, WebResourceError error) {
            app.onReceivedError(view, request, error);
        }

        @Override
        public void onReceivedHttpError(WebView view, WebResourceRequest request, WebResourceResponse response) {
            app.onReceivedHttpError(view, request, response);
        }

        @Override
        public void onReceivedSslError(WebView view, SslErrorHandler handler, SslError error) {
            app.onReceivedSslError(view, handler, error);
        }

        @Override
        public boolean onRenderProcessGone(WebView view, RenderProcessGoneDetail detail) {
            return app.onRenderProcessGone(view, detail);
        }
    }
}
