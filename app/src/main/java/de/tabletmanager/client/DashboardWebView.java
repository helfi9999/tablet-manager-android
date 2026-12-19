package de.tabletmanager.client;

import android.content.Context;
import android.webkit.WebView;

/**
 * Optional lock of the main native viewport at (0,0).
 * Native scrolling is clamped before overscroll; the outer HTML document is locked too.
 * Touch events still reach buttons, sliders and scrollable widgets.
 */
final class DashboardWebView extends WebView {
    private boolean positionLocked;
    private boolean correcting;
    private boolean savedHorizontalScrollbar, savedVerticalScrollbar;
    private int savedOverscroll;

    DashboardWebView(Context context) {
        super(context);
    }

    void setPositionLocked(boolean locked) {
        if(positionLocked==locked)return;
        if(locked) {
            savedHorizontalScrollbar=isHorizontalScrollBarEnabled();
            savedVerticalScrollbar=isVerticalScrollBarEnabled();
            savedOverscroll=getOverScrollMode();
            positionLocked=true;
            setHorizontalScrollBarEnabled(false);
            setVerticalScrollBarEnabled(false);
            setOverScrollMode(OVER_SCROLL_NEVER);
            scrollTo(0,0);
        } else {
            positionLocked=false;
            setHorizontalScrollBarEnabled(savedHorizontalScrollbar);
            setVerticalScrollBarEnabled(savedVerticalScrollbar);
            setOverScrollMode(savedOverscroll);
        }
        applyDocumentLock();
    }

    // A renderer can scroll the HTML root independently of Android View.scrollTo.
    // Apply only a fixed local style; do not modify widget elements or intercept touch.
    void applyDocumentLock() {
        String url=getUrl();
        if(url!=null&&(url.startsWith("http://")||url.startsWith("https://")))
            evaluateJavascript(WebDisplayPolicy.viewportLockScript(positionLocked),null);
    }

    @Override protected boolean overScrollBy(int deltaX,int deltaY,int scrollX,int scrollY,
            int scrollRangeX,int scrollRangeY,int maxOverScrollX,int maxOverScrollY,boolean isTouchEvent) {
        if(positionLocked) {
            if(getScrollX()!=0||getScrollY()!=0)scrollTo(0,0);
            return true;
        }
        return super.overScrollBy(deltaX,deltaY,scrollX,scrollY,scrollRangeX,scrollRangeY,
            maxOverScrollX,maxOverScrollY,isTouchEvent);
    }

    @Override public void scrollTo(int x,int y) {
        super.scrollTo(WebDisplayPolicy.scrollCoordinate(positionLocked,x),
            WebDisplayPolicy.scrollCoordinate(positionLocked,y));
    }

    @Override protected void onOverScrolled(int x,int y,boolean clampedX,boolean clampedY) {
        if(positionLocked)super.onOverScrolled(0,0,true,true);
        else super.onOverScrolled(x,y,clampedX,clampedY);
    }

    @Override protected void onScrollChanged(int x,int y,int oldX,int oldY) {
        super.onScrollChanged(x,y,oldX,oldY);
        // Fallback for renderer-driven changes that do not go through scrollTo.
        if(positionLocked&&!correcting&&(x!=0||y!=0)) {
            correcting=true;
            try {super.scrollTo(0,0);}finally{correcting=false;}
        }
    }
}
