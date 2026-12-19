package de.tabletmanager.client;

/** Device-local WebView rendering options and optional outer-document scroll lock. */
final class WebDisplayPolicy {
    static final int DEFAULT_SCALE=0, DEFAULT_TEXT=100;
    static final int MIN_SCALE=10, MAX_SCALE=300, MIN_TEXT=50, MAX_TEXT=200;

    static boolean validScale(int value) {
        return value==0||(value>=MIN_SCALE&&value<=MAX_SCALE);
    }

    static boolean validText(int value) {
        return value>=MIN_TEXT&&value<=MAX_TEXT;
    }

    static final class Settings {
        final boolean zoom,overview,wide,desktop,reset,lock;
        final int initialScale,textZoom;

        Settings(boolean zoom,boolean overview,boolean wide,int scale,int text,boolean desktop,boolean reset,boolean lock) {
            if(!validScale(scale)||!validText(text))throw new IllegalArgumentException("Invalid scale");
            this.zoom=zoom;this.overview=overview;this.wide=wide;this.initialScale=scale;
            this.textZoom=text;this.desktop=desktop;this.reset=reset;this.lock=lock;
        }
    }

    static Settings defaults() {
        return new Settings(false,false,false,DEFAULT_SCALE,DEFAULT_TEXT,false,false,false);
    }

    static boolean effectiveZoom(Settings s) {
        return s.zoom&&!s.lock;
    }

    static int scrollCoordinate(boolean locked,int coordinate) {
        return locked?0:coordinate;
    }

    // ES5-compatible for Android 7.1 WebView; no external data, no JS bridge.
    // Keep nested widget styles/handlers untouched; remove only our own style on unlock.
    static String viewportLockScript(boolean locked) {
        String prefix="(function(){var id='tm-client-viewport-lock-9a42';"+
            "var style=document.getElementById(id);";
        if(!locked)return prefix+"if(style&&style.getAttribute('data-tm-lock')==='1'&&style.parentNode)style.parentNode.removeChild(style);})();";
        return prefix+
            "if(!style){var root=document.head||document.documentElement;if(!root)return;"+
            "style=document.createElement('style');style.id=id;style.setAttribute('data-tm-lock','1');"+
            "style.textContent='html,body{overflow:hidden!important;overscroll-behavior:none!important;}';"+
            "root.appendChild(style);}"+
            "if(style.getAttribute('data-tm-lock')==='1')window.scrollTo(0,0);})();";
    }

    static boolean requiresReload(Settings previous,Settings next) {
        return previous.wide!=next.wide||previous.overview!=next.overview||
            previous.initialScale!=next.initialScale||previous.desktop!=next.desktop;
    }

    static boolean initialScaleChanged(Settings previous,Settings next) {
        return previous==null||previous.initialScale!=next.initialScale||
            previous.wide!=next.wide||previous.overview!=next.overview;
    }

    // Request desktop content, but keep the real Chromium/WebKit version.
    // The WebView remains Android and responsive layouts can still detect the viewport.
    static String userAgent(String original,boolean desktop) {
        if(!desktop||original==null)return original;
        return original.replaceFirst("\\([^)]*\\bAndroid\\b[^)]*\\)","(X11; Linux x86_64)")
            .replace(" Mobile "," ").replace(" Version/4.0 "," ").replace("; wv","");
    }
}
